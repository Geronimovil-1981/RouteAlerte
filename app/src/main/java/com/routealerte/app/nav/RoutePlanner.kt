package com.routealerte.app.nav

import com.routealerte.app.data.Report

/**
 * Choix de l'itinéraire parmi les alternatives proposées par OSRM.
 *
 * Seuls les obstacles réels (accident, route fermée, bouchon, travaux) pénalisent un trajet.
 * Les contrôles de police ne sont jamais pris en compte ici (pénalité nulle dans [com.routealerte.app.data.ReportType]).
 */
object RoutePlanner {
    /** Distance max (m) entre un signalement et le tracé pour le considérer "sur la route". */
    const val ON_ROUTE_TOLERANCE_M = 40.0

    fun score(route: Route, reports: List<Report>): Double =
        route.durationS + blockingOnRoute(route, reports).sumOf { it.type.avoidPenaltyS }

    fun choose(routes: List<Route>, reports: List<Report>): Route =
        routes.minBy { score(it, reports) }

    /** Signalements bloquants situés sur le tracé, après la position [fromAlong]. */
    fun blockingOnRoute(route: Route, reports: List<Report>, fromAlong: Double = 0.0): List<Report> =
        reports.filter { r ->
            r.type.blocksRoute && route.polyline.snap(r.position).let {
                it.distanceToLine < ON_ROUTE_TOLERANCE_M && it.along >= fromAlong
            }
        }
}
