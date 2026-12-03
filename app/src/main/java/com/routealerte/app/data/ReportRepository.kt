package com.routealerte.app.data

import com.routealerte.app.geo.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.OffsetDateTime
import java.util.UUID

interface ReportRepository {
    suspend fun fetch(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double): List<Report>
    suspend fun create(type: ReportType, position: LatLon)
    suspend fun vote(reportId: String, stillThere: Boolean)
}

/**
 * Signalements partagés entre tous les utilisateurs via Supabase (API REST PostgREST).
 * Le schéma de la base est dans supabase/schema.sql.
 */
class SupabaseReportRepository(
    private val http: OkHttpClient,
    baseUrl: String,
    private val anonKey: String,
    private val deviceId: String,
) : ReportRepository {

    private val rest = baseUrl.trimEnd('/') + "/rest/v1"
    private val jsonType = "application/json".toMediaType()

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("apikey", anonKey)
        .header("Authorization", "Bearer $anonKey")

    private fun execute(req: Request): String =
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { JSONObject(body).optString("message") }.getOrNull()
                throw IOException(msg?.takeIf { it.isNotBlank() } ?: "Erreur serveur ${resp.code}")
            }
            body
        }

    override suspend fun fetch(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double): List<Report> =
        withContext(Dispatchers.IO) {
            val url = "$rest/active_reports?select=id,type,lat,lon,created_at,confirmations" +
                "&lat=gte.$minLat&lat=lte.$maxLat&lon=gte.$minLon&lon=lte.$maxLon&limit=500"
            parseReports(execute(request(url).get().build()))
        }

    override suspend fun create(type: ReportType, position: LatLon) = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("p_type", type.name)
            .put("p_lat", position.lat)
            .put("p_lon", position.lon)
            .put("p_device", deviceId)
        execute(request("$rest/rpc/create_report").post(body.toString().toRequestBody(jsonType)).build())
        Unit
    }

    override suspend fun vote(reportId: String, stillThere: Boolean) = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("p_id", reportId)
            .put("p_still_there", stillThere)
            .put("p_device", deviceId)
        execute(request("$rest/rpc/vote_report").post(body.toString().toRequestBody(jsonType)).build())
        Unit
    }

    companion object {
        fun parseReports(json: String): List<Report> {
            val arr = JSONArray(json)
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val type = runCatching { ReportType.valueOf(o.getString("type")) }.getOrNull()
                    ?: return@mapNotNull null
                Report(
                    id = o.getString("id"),
                    type = type,
                    position = LatLon(o.getDouble("lat"), o.getDouble("lon")),
                    createdAtMs = runCatching {
                        OffsetDateTime.parse(o.getString("created_at")).toInstant().toEpochMilli()
                    }.getOrDefault(System.currentTimeMillis()),
                    confirmations = o.optInt("confirmations", 1),
                )
            }
        }
    }
}

/**
 * Mode démo hors ligne (aucun Supabase configuré) : les signalements restent sur le téléphone.
 * Pratique pour tester l'appli seul.
 */
class LocalReportRepository : ReportRepository {
    private val mutex = Mutex()
    private val reports = mutableListOf<Report>()
    private val ttlMs = 60 * 60 * 1000L

    override suspend fun fetch(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double) = mutex.withLock {
        val now = System.currentTimeMillis()
        reports.removeAll { now - it.createdAtMs > ttlMs }
        reports.filter { it.position.lat in minLat..maxLat && it.position.lon in minLon..maxLon }
    }

    override suspend fun create(type: ReportType, position: LatLon) = mutex.withLock {
        reports += Report(UUID.randomUUID().toString(), type, position, System.currentTimeMillis(), 1)
        Unit
    }

    override suspend fun vote(reportId: String, stillThere: Boolean) = mutex.withLock {
        val i = reports.indexOfFirst { it.id == reportId }
        if (i >= 0) {
            if (stillThere) reports[i] = reports[i].copy(
                confirmations = reports[i].confirmations + 1,
                createdAtMs = System.currentTimeMillis(),
            ) else reports.removeAt(i)
        }
        Unit
    }
}
