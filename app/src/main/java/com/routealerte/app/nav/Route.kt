package com.routealerte.app.nav

import com.routealerte.app.geo.LatLon
import com.routealerte.app.geo.Polyline
import org.json.JSONObject

data class Step(
    val instruction: String,
    val type: String,
    val location: LatLon,
    /** Position de la manœuvre le long du tracé (mètres depuis le départ). */
    val along: Double,
)

class Route(
    val polyline: Polyline,
    val durationS: Double,
    val distanceM: Double,
    val steps: List<Step>,
    /** Vitesse maximale (km/h) par segment du tracé, null si inconnue. */
    val maxSpeedKmh: List<Int?>,
)

/** Lecture des réponses du serveur de calcul d'itinéraire OSRM. */
object OsrmParser {

    fun parse(json: String): List<Route> {
        val root = JSONObject(json)
        if (root.optString("code") != "Ok") return emptyList()
        val routes = root.optJSONArray("routes") ?: return emptyList()
        return (0 until routes.length()).map { parseRoute(routes.getJSONObject(it)) }
    }

    private fun parseRoute(r: JSONObject): Route {
        val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
        val points = (0 until coords.length()).map {
            val c = coords.getJSONArray(it)
            LatLon(c.getDouble(1), c.getDouble(0))
        }
        val polyline = Polyline(points)

        val steps = mutableListOf<Step>()
        val maxSpeeds = mutableListOf<Int?>()
        val legs = r.optJSONArray("legs")
        if (legs != null) {
            for (l in 0 until legs.length()) {
                val leg = legs.getJSONObject(l)
                val jsSteps = leg.optJSONArray("steps")
                if (jsSteps != null) {
                    for (s in 0 until jsSteps.length()) {
                        val st = jsSteps.getJSONObject(s)
                        val m = st.getJSONObject("maneuver")
                        val loc = m.getJSONArray("location")
                        val pos = LatLon(loc.getDouble(1), loc.getDouble(0))
                        val type = m.optString("type")
                        steps += Step(
                            instruction = Instructions.french(
                                type = type,
                                modifier = m.optString("modifier"),
                                road = st.optString("name"),
                                exit = m.optInt("exit", 0),
                            ),
                            type = type,
                            location = pos,
                            along = polyline.snap(pos).along,
                        )
                    }
                }
                val ann = leg.optJSONObject("annotation")?.optJSONArray("maxspeed")
                if (ann != null) {
                    for (i in 0 until ann.length()) {
                        val o = ann.optJSONObject(i)
                        val speed = o?.optInt("speed", -1) ?: -1
                        val unit = o?.optString("unit") ?: ""
                        maxSpeeds += when {
                            speed <= 0 -> null
                            unit == "mph" -> (speed * 1.609).toInt()
                            else -> speed
                        }
                    }
                }
            }
        }
        return Route(
            polyline = polyline,
            durationS = r.optDouble("duration", 0.0),
            distanceM = r.optDouble("distance", polyline.length),
            steps = steps,
            maxSpeedKmh = maxSpeeds,
        )
    }
}

/** Traduction des manœuvres OSRM en consignes vocales françaises. */
object Instructions {
    private fun direction(modifier: String): String = when (modifier) {
        "left" -> "tournez à gauche"
        "right" -> "tournez à droite"
        "slight left" -> "serrez à gauche"
        "slight right" -> "serrez à droite"
        "sharp left" -> "tournez franchement à gauche"
        "sharp right" -> "tournez franchement à droite"
        "uturn" -> "faites demi-tour"
        else -> "continuez tout droit"
    }

    fun french(type: String, modifier: String, road: String, exit: Int): String {
        val on = if (road.isNotBlank()) " sur $road" else ""
        return when (type) {
            "depart" -> "Partez$on"
            "arrive" -> "Vous arrivez à destination"
            "roundabout", "rotary" ->
                if (exit > 0) "Au rond-point, prenez la ${ordinal(exit)} sortie$on"
                else "Au rond-point, continuez$on"
            "exit roundabout", "exit rotary" -> "Sortez du rond-point$on"
            "merge" -> "Insérez-vous$on"
            "on ramp" -> "Prenez la bretelle$on"
            "off ramp" -> "Prenez la sortie$on"
            "fork" -> "À l'embranchement, ${direction(modifier)}$on"
            "end of road" -> "Au bout de la route, ${direction(modifier)}$on"
            "continue", "new name" ->
                if (modifier == "uturn") "Faites demi-tour$on" else "Continuez$on"
            else -> direction(modifier).replaceFirstChar { it.uppercase() } + on
        }
    }

    private fun ordinal(n: Int) = if (n == 1) "1re" else "${n}e"
}
