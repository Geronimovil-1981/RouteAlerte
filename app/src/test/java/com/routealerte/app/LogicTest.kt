package com.routealerte.app

import com.routealerte.app.data.NominatimGeocoder
import com.routealerte.app.data.Report
import com.routealerte.app.data.ReportType
import com.routealerte.app.data.SupabaseReportRepository
import com.routealerte.app.geo.Geo
import com.routealerte.app.geo.LatLon
import com.routealerte.app.geo.Polyline
import com.routealerte.app.nav.Instructions
import com.routealerte.app.nav.OsrmParser
import com.routealerte.app.nav.RoutePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    private val paris = LatLon(48.8566, 2.3522)
    private val lyon = LatLon(45.7640, 4.8357)

    @Test fun distanceParisLyon() {
        val d = Geo.distance(paris, lyon)
        assertTrue("distance=$d", d in 390_000.0..395_000.0)
    }

    @Test fun snapOnPolyline() {
        val line = Polyline(listOf(LatLon(48.0, 2.0), LatLon(48.0, 2.01), LatLon(48.0, 2.02)))
        val s = line.snap(LatLon(48.0001, 2.015))
        assertEquals(1, s.segment)
        assertTrue(s.distanceToLine in 10.0..12.5)
        assertEquals(line.length * 0.75, s.along, 5.0)
    }

    private fun osrmJson(vararg routes: Pair<Double, List<LatLon>>): String = buildString {
        append("""{"code":"Ok","routes":[""")
        routes.forEachIndexed { i, (dur, pts) ->
            if (i > 0) append(",")
            val coords = pts.joinToString(",") { "[${it.lon},${it.lat}]" }
            val first = pts.first(); val last = pts.last()
            val speeds = (1 until pts.size).joinToString(",") { if (it == 1) """{"speed":50,"unit":"km/h"}""" else """{"unknown":true}""" }
            append(
                """{"duration":$dur,"distance":1000,"geometry":{"type":"LineString","coordinates":[$coords]},
                "legs":[{"steps":[
                  {"name":"Rue A","maneuver":{"type":"depart","location":[${first.lon},${first.lat}]}},
                  {"name":"","maneuver":{"type":"arrive","location":[${last.lon},${last.lat}]}}],
                 "annotation":{"maxspeed":[$speeds]}}]}"""
            )
        }
        append("]}")
    }

    private val direct = listOf(LatLon(48.0, 2.0), LatLon(48.0, 2.01), LatLon(48.0, 2.02))
    private val detour = listOf(LatLon(48.0, 2.0), LatLon(48.01, 2.01), LatLon(48.0, 2.02))

    @Test fun parseOsrm() {
        val routes = OsrmParser.parse(osrmJson(600.0 to direct))
        assertEquals(1, routes.size)
        val r = routes[0]
        assertEquals(3, r.polyline.points.size)
        assertEquals("Partez sur Rue A", r.steps[0].instruction)
        assertEquals(listOf(50, null), r.maxSpeedKmh)
        assertEquals(r.polyline.length, r.steps[1].along, 1.0)
    }

    @Test fun accidentOnRouteChoosesDetour() {
        val routes = OsrmParser.parse(osrmJson(600.0 to direct, 700.0 to detour))
        val accident = Report("a", ReportType.ACCIDENT, LatLon(48.0, 2.01), 0, 1)
        assertSame(routes[1], RoutePlanner.choose(routes, listOf(accident)))
        assertSame(routes[0], RoutePlanner.choose(routes, emptyList()))
    }

    @Test fun policeNeverChangesRoute() {
        val routes = OsrmParser.parse(osrmJson(600.0 to direct, 700.0 to detour))
        val police = Report("p", ReportType.POLICE, LatLon(48.0, 2.01), 0, 5)
        assertSame(routes[0], RoutePlanner.choose(routes, listOf(police)))
        assertTrue(RoutePlanner.blockingOnRoute(routes[0], listOf(police)).isEmpty())
    }

    @Test fun frenchInstructions() {
        assertEquals("Tournez à gauche sur Rue X", Instructions.french("turn", "left", "Rue X", 0))
        assertEquals("Au rond-point, prenez la 2e sortie", Instructions.french("roundabout", "", "", 2))
    }

    @Test fun parseSupabaseReports() {
        val json = """[{"id":"1","type":"POLICE","lat":48.1,"lon":2.2,"created_at":"2026-12-03T10:00:00.123456+00:00","confirmations":3},
                       {"id":"2","type":"UNKNOWN","lat":0,"lon":0,"created_at":"x","confirmations":1}]"""
        val list = SupabaseReportRepository.parseReports(json)
        assertEquals(1, list.size)
        assertEquals(ReportType.POLICE, list[0].type)
        assertEquals(1796292000123L, list[0].createdAtMs)
    }

    @Test fun parseNominatim() {
        val p = NominatimGeocoder.parse("""[{"display_name":"Lyon, France","lat":"45.76","lon":"4.83"}]""")
        assertEquals("Lyon, France", p[0].name)
        assertEquals(4.83, p[0].position.lon, 1e-9)
    }
}
