package com.routealerte.app.data

import com.routealerte.app.geo.LatLon
import com.routealerte.app.nav.OsrmParser
import com.routealerte.app.nav.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException

private const val USER_AGENT = "RouteAlerte/1.0 (Android)"

private fun OkHttpClient.getString(url: String): String {
    val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
    return newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
        resp.body?.string().orEmpty()
    }
}

/** Calcul d'itinéraire avec OSRM (gratuit, basé sur OpenStreetMap). */
class OsrmClient(private val http: OkHttpClient, baseUrl: String) {
    private val base = baseUrl.trimEnd('/')

    suspend fun routes(from: LatLon, to: LatLon): List<Route> = withContext(Dispatchers.IO) {
        val url = "$base/route/v1/driving/${from.lon},${from.lat};${to.lon},${to.lat}" +
            "?overview=full&geometries=geojson&steps=true&alternatives=true&annotations=maxspeed"
        OsrmParser.parse(http.getString(url))
    }
}

/** Recherche d'adresse avec Nominatim (OpenStreetMap, gratuit). */
class NominatimGeocoder(private val http: OkHttpClient) {

    suspend fun search(query: String, near: LatLon?): List<Place> = withContext(Dispatchers.IO) {
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("limit", "6")
            .addQueryParameter("accept-language", "fr")
            .apply {
                if (near != null) {
                    // Favorise les résultats proches sans exclure les autres.
                    addQueryParameter(
                        "viewbox",
                        "${near.lon - 1},${near.lat + 1},${near.lon + 1},${near.lat - 1}",
                    )
                }
            }
            .build()
        parse(http.getString(url.toString()))
    }

    companion object {
        fun parse(json: String): List<Place> {
            val arr = JSONArray(json)
            return (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Place(
                    name = o.optString("display_name"),
                    position = LatLon(o.getString("lat").toDouble(), o.getString("lon").toDouble()),
                )
            }
        }
    }
}
