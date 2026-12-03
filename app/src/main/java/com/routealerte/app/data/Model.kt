package com.routealerte.app.data

import com.routealerte.app.geo.LatLon

/**
 * Types de signalements.
 *
 * [avoidPenaltyS] = pénalité (en secondes) ajoutée à un itinéraire qui passe sur ce signalement.
 * Elle sert à choisir un trajet qui évite les vrais obstacles (accident, route fermée, bouchon).
 * Les contrôles de police ont volontairement une pénalité de 0 : ils sont affichés et annoncés,
 * mais ne modifient jamais l'itinéraire.
 */
enum class ReportType(
    val label: String,
    val emoji: String,
    val color: Long,
    val spoken: String,
    val avoidPenaltyS: Double,
) {
    POLICE("Contrôle de police", "🚓", 0xFF1E5BC6, "Contrôle de police signalé", 0.0),
    ACCIDENT("Accident", "💥", 0xFFD32F2F, "Accident signalé", 600.0),
    TRAFFIC("Bouchon", "🚗", 0xFFE65100, "Bouchon signalé", 300.0),
    WORKS("Travaux", "🚧", 0xFFF9A825, "Travaux signalés", 120.0),
    HAZARD("Danger sur la route", "⚠️", 0xFF6A1B9A, "Danger signalé", 0.0),
    CLOSED("Route fermée", "⛔", 0xFF212121, "Route fermée signalée", 7200.0);

    val blocksRoute: Boolean get() = avoidPenaltyS > 0.0
}

data class Report(
    val id: String,
    val type: ReportType,
    val position: LatLon,
    val createdAtMs: Long,
    val confirmations: Int,
)

data class Place(val name: String, val position: LatLon)
