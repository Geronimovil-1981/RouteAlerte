package com.routealerte.app.nav

import java.util.Locale
import kotlin.math.roundToInt

object Format {
    fun distance(m: Double): String =
        if (m >= 1000) String.format(Locale.FRANCE, "%.1f km", m / 1000)
        else "${((m / 10).roundToInt() * 10).coerceAtLeast(0)} m"

    fun spokenDistance(m: Double): String =
        if (m >= 1000) {
            val km = (m / 100).roundToInt() / 10.0
            if (km == km.toInt().toDouble()) "${km.toInt()} kilomètre${if (km >= 2) "s" else ""}"
            else String.format(Locale.FRANCE, "%.1f kilomètres", km)
        } else "${((m / 50).roundToInt() * 50).coerceAtLeast(50)} mètres"

    fun duration(s: Double): String {
        val min = (s / 60).roundToInt()
        return if (min < 60) "$min min" else "${min / 60} h ${"%02d".format(min % 60)}"
    }
}
