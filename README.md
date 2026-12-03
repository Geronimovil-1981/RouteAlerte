# RouteAlerte

Application Android de navigation communautaire, dans l'esprit de Waze :
GPS avec guidage vocal, signalements partagés entre utilisateurs (contrôles de police,
accidents, bouchons, travaux, dangers, routes fermées) et nouvel itinéraire automatique
quand un accident, une route fermée ou un bouchon apparaît sur le trajet.

Tout est gratuit : carte OpenStreetMap (OpenFreeMap), itinéraires OSRM, recherche
d'adresse Nominatim, base de données Supabase (offre gratuite).

## Fonctionnalités

- Carte avec ta position, recherche d'adresse, ou appui long sur la carte pour choisir une destination.
- Guidage étape par étape avec voix française, recalcul si tu sors de l'itinéraire.
- Bouton **Signaler** : contrôle de police, accident, bouchon, travaux, danger, route fermée.
- Alerte visuelle et vocale à l'approche d'un signalement, avec vote « Toujours là / Parti ».
- Les signalements expirent tout seuls (contrôle de police : 1 h, bouchon : 30 min…).
- Itinéraire qui évite les accidents, routes fermées, bouchons et travaux signalés.
- Affichage de la vitesse et de la limitation (quand OpenStreetMap la connaît), alerte en cas d'excès.

**Contrôles de police** : ils sont affichés et annoncés, mais ne modifient jamais l'itinéraire.
Pour respecter le décret n° 2021-468, la table `restricted_zones` de Supabase permet de
masquer les contrôles dans une zone et sur une période notifiées par la préfecture.

## 1. Base de données

Une base Supabase est **déjà créée et configurée** (projet `routealerte`, hébergé à Paris) :
l'appli s'y connecte automatiquement, rien à faire.

Pour utiliser une autre base à la place :

1. Crée un compte sur https://supabase.com puis un nouveau projet.
2. Ouvre **SQL Editor → New query**, colle le contenu de `supabase/schema.sql` et clique sur **Run**.
3. Dans **Project Settings → API**, copie l'**URL du projet** et la clé **anon public**, puis mets-les dans `local.properties` (voir `local.properties.example`).

Sans Supabase, l'appli marche quand même en **mode démo** : les signalements restent sur le téléphone.

## 2a. Compiler avec Android Studio

1. Installe Android Studio (gratuit) puis ouvre le dossier `RouteAlerte`.
2. Branche ton téléphone (mode développeur + débogage USB) et clique sur ▶ **Run**.
   Ou bien **Build → Build APK(s)** pour obtenir le fichier APK.

## 2b. Ou compiler sur GitHub, sans rien installer

1. Mets ce dossier dans un dépôt GitHub.
2. Chaque push lance la compilation (onglet **Actions**). L'APK est à télécharger dans la section
   **Artifacts** du build terminé.
3. Copie l'APK sur ton téléphone et ouvre-le (autorise l'installation d'applis inconnues).

## Bloquer les contrôles sur une zone (interdiction préfectorale)

Dans Supabase → **Table Editor → restricted_zones**, ajoute une ligne : latitude, longitude,
rayon en mètres, début et fin. Pendant cette période, les contrôles de police de la zone
ne sont plus envoyés aux téléphones.

## Limites à connaître

- Les serveurs gratuits OSRM (`router.project-osrm.org`) et Nominatim sont des serveurs de
  démonstration, prévus pour un usage léger. Pour beaucoup d'utilisateurs, héberge ton propre
  OSRM (ou utilise GraphHopper) et change `osrm.url` dans `local.properties`.
- L'appli doit rester ouverte à l'écran pendant la navigation (pas de service en arrière-plan).
- L'APK « release » est signé avec la clé de debug : parfait pour l'installer toi-même,
  mais il faut ta propre clé pour publier sur le Play Store (compte développeur : 25 $ une fois).

## Structure du code

```
app/src/main/java/com/routealerte/app/
  geo/Geo.kt                 distances, projection sur le tracé
  data/Model.kt              types de signalements
  data/ReportRepository.kt   Supabase + mode démo
  data/RemoteServices.kt     OSRM (itinéraires) et Nominatim (adresses)
  nav/Route.kt               lecture des itinéraires, consignes en français
  nav/RoutePlanner.kt        choix de l'itinéraire qui évite les obstacles
  nav/LocationSource.kt      GPS
  nav/Speaker.kt             synthèse vocale
  ui/MainViewModel.kt        logique de navigation et d'alertes
  ui/MapLibreView.kt         carte
  ui/MainActivity.kt         écrans
supabase/schema.sql          base de données
```
