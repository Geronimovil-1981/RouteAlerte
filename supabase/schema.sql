-- RouteAlerte : schéma de la base Supabase
-- À coller dans Supabase > SQL Editor > New query, puis "Run".

-- 1. Tables ------------------------------------------------------------------

create table if not exists public.reports (
  id            uuid primary key default gen_random_uuid(),
  type          text not null check (type in ('POLICE','ACCIDENT','TRAFFIC','WORKS','HAZARD','CLOSED')),
  lat           double precision not null check (lat between -90 and 90),
  lon           double precision not null check (lon between -180 and 180),
  device_id     text not null,
  created_at    timestamptz not null default now(),
  expires_at    timestamptz not null,
  confirmations int not null default 1,
  dismissals    int not null default 0
);
create index if not exists reports_geo_idx on public.reports (lat, lon);
create index if not exists reports_expires_idx on public.reports (expires_at);

create table if not exists public.report_votes (
  report_id   uuid not null references public.reports(id) on delete cascade,
  device_id   text not null,
  still_there boolean not null,
  created_at  timestamptz not null default now(),
  primary key (report_id, device_id)
);

-- Zones d'interdiction de diffusion des contrôles (décret n° 2021-468).
-- Quand la préfecture notifie une interdiction, ajoutez une ligne ici :
-- les contrôles de police situés dans la zone ne sont plus envoyés aux applis
-- pendant la période indiquée.
create table if not exists public.restricted_zones (
  id         bigint generated always as identity primary key,
  lat        double precision not null,
  lon        double precision not null,
  radius_m   double precision not null default 10000,
  starts_at  timestamptz not null,
  ends_at    timestamptz not null,
  reference  text
);

-- Aucun accès direct aux tables depuis l'appli : tout passe par la vue et les fonctions.
alter table public.reports enable row level security;
alter table public.report_votes enable row level security;
alter table public.restricted_zones enable row level security;
revoke all on public.reports, public.report_votes, public.restricted_zones from anon, authenticated;

-- 2. Distance en mètres -------------------------------------------------------

create or replace function public.distance_m(lat1 double precision, lon1 double precision,
                                             lat2 double precision, lon2 double precision)
returns double precision language sql immutable as $$
  select 2 * 6371000 * asin(least(1, sqrt(
    power(sin(radians(lat2 - lat1) / 2), 2) +
    cos(radians(lat1)) * cos(radians(lat2)) * power(sin(radians(lon2 - lon1) / 2), 2)
  )))
$$;

-- 3. Signalements visibles par l'appli -------------------------------------------

create or replace view public.active_reports as
select r.id, r.type, r.lat, r.lon, r.created_at, r.confirmations
from public.reports r
where r.expires_at > now()
  and r.dismissals < r.confirmations + 1
  and not (
    r.type = 'POLICE' and exists (
      select 1 from public.restricted_zones z
      where now() between z.starts_at and z.ends_at
        and public.distance_m(r.lat, r.lon, z.lat, z.lon) <= z.radius_m
    )
  );

grant select on public.active_reports to anon, authenticated;

-- 4. Créer un signalement --------------------------------------------------------

create or replace function public.create_report(p_type text, p_lat double precision,
                                                p_lon double precision, p_device text)
returns uuid language plpgsql security definer set search_path = public as $$
declare
  v_id    uuid;
  v_ttl   interval;
  v_count int;
begin
  if length(coalesce(p_device, '')) < 8 then
    raise exception 'Identifiant d''appareil invalide';
  end if;

  select count(*) into v_count from reports
   where device_id = p_device and created_at > now() - interval '1 hour';
  if v_count >= 10 then
    raise exception 'Trop de signalements, réessayez plus tard';
  end if;

  v_ttl := case p_type
    when 'POLICE'   then interval '1 hour'
    when 'ACCIDENT' then interval '1 hour'
    when 'TRAFFIC'  then interval '30 minutes'
    when 'WORKS'    then interval '24 hours'
    when 'HAZARD'   then interval '2 hours'
    when 'CLOSED'   then interval '12 hours'
  end;
  if v_ttl is null then
    raise exception 'Type de signalement inconnu';
  end if;

  -- Même signalement déjà présent à moins de 150 m : on le confirme au lieu d'en créer un autre.
  select id into v_id from reports
   where type = p_type and expires_at > now()
     and lat between p_lat - 0.01 and p_lat + 0.01
     and lon between p_lon - 0.02 and p_lon + 0.02
     and distance_m(lat, lon, p_lat, p_lon) < 150
   order by created_at desc limit 1;

  if v_id is not null then
    insert into report_votes (report_id, device_id, still_there)
    values (v_id, p_device, true) on conflict do nothing;
    if found then
      update reports set confirmations = confirmations + 1,
                         expires_at = greatest(expires_at, now() + v_ttl)
       where id = v_id;
    end if;
    return v_id;
  end if;

  insert into reports (type, lat, lon, device_id, expires_at)
  values (p_type, p_lat, p_lon, p_device, now() + v_ttl)
  returning id into v_id;
  insert into report_votes (report_id, device_id, still_there) values (v_id, p_device, true);
  return v_id;
end $$;

-- 5. Voter "toujours là" / "parti" -------------------------------------------------

create or replace function public.vote_report(p_id uuid, p_still_there boolean, p_device text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if length(coalesce(p_device, '')) < 8 then
    raise exception 'Identifiant d''appareil invalide';
  end if;
  insert into report_votes (report_id, device_id, still_there)
  values (p_id, p_device, p_still_there) on conflict do nothing;
  if not found then
    return; -- cet appareil a déjà voté
  end if;
  if p_still_there then
    update reports set confirmations = confirmations + 1,
                       expires_at = greatest(expires_at, now() + interval '30 minutes')
     where id = p_id;
  else
    update reports set dismissals = dismissals + 1 where id = p_id;
  end if;
end $$;

revoke all on function public.create_report(text, double precision, double precision, text) from public;
revoke all on function public.vote_report(uuid, boolean, text) from public;
grant execute on function public.create_report(text, double precision, double precision, text) to anon, authenticated;
grant execute on function public.vote_report(uuid, boolean, text) to anon, authenticated;

-- 6. (Optionnel) Ménage automatique des vieux signalements, si pg_cron est activé :
-- select cron.schedule('purge-reports', '0 * * * *',
--   $$delete from public.reports where expires_at < now() - interval '1 day'$$);
