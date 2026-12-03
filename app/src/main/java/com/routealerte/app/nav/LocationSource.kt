package com.routealerte.app.nav

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Positions GPS (une par seconde). La permission doit déjà être accordée. */
@SuppressLint("MissingPermission")
fun locationUpdates(context: Context): Flow<Location> = callbackFlow {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            trySend(location)
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Requis sur Android < 10")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

    providers.firstNotNullOfOrNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        ?.let { trySend(it) }

    for (p in providers) {
        lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
    }
    awaitClose { lm.removeUpdates(listener) }
}
