package com.routealerte.app.geo

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Distance en mètres entre deux points (formule de haversine). */
    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(h)))
    }

    /**
     * Projette [p] sur le segment [a]-[b].
     * Retourne la fraction t (0..1) le long du segment et la distance en mètres au segment.
     */
    fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
        val k = cos(Math.toRadians(p.lat))
        val ax = a.lon * k
        val bx = b.lon * k
        val px = p.lon * k
        val dx = bx - ax
        val dy = b.lat - a.lat
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (p.lat - a.lat) * dy) / len2).coerceIn(0.0, 1.0)
        val proj = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
        return t to distance(p, proj)
    }
}

/** Une ligne (tracé d'itinéraire) avec les distances cumulées pour se repérer dessus. */
class Polyline(val points: List<LatLon>) {
    /** cumulative[i] = distance depuis le début jusqu'au point i. */
    val cumulative: DoubleArray = DoubleArray(points.size).also { arr ->
        for (i in 1 until points.size) arr[i] = arr[i - 1] + Geo.distance(points[i - 1], points[i])
    }
    val length: Double get() = if (cumulative.isEmpty()) 0.0 else cumulative.last()

    data class Snap(
        /** Indice du segment le plus proche (entre points[segment] et points[segment + 1]). */
        val segment: Int,
        /** Distance en mètres entre le point et le tracé. */
        val distanceToLine: Double,
        /** Distance parcourue le long du tracé jusqu'au point projeté. */
        val along: Double,
    )

    fun snap(p: LatLon): Snap {
        if (points.size < 2) {
            val d = points.firstOrNull()?.let { Geo.distance(p, it) } ?: Double.MAX_VALUE
            return Snap(0, d, 0.0)
        }
        var best = Snap(0, Double.MAX_VALUE, 0.0)
        for (i in 0 until points.size - 1) {
            val (t, d) = Geo.projectOnSegment(p, points[i], points[i + 1])
            if (d < best.distanceToLine) {
                val segLen = cumulative[i + 1] - cumulative[i]
                best = Snap(i, d, cumulative[i] + t * segLen)
            }
        }
        return best
    }

    fun bounds(): DoubleArray { // minLat, minLon, maxLat, maxLon
        var minLat = 90.0; var minLon = 180.0; var maxLat = -90.0; var maxLon = -180.0
        for (pt in points) {
            if (pt.lat < minLat) minLat = pt.lat
            if (pt.lat > maxLat) maxLat = pt.lat
            if (pt.lon < minLon) minLon = pt.lon
            if (pt.lon > maxLon) maxLon = pt.lon
        }
        return doubleArrayOf(minLat, minLon, maxLat, maxLon)
    }
}
