package com.smartcane.app.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

data class Position(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float,
    val measuredAtMillis: Long,
    val heading: Double?,
) {
    fun isFresh(nowMillis: Long = SystemClock.elapsedRealtime()): Boolean =
        nowMillis - measuredAtMillis in 0..12_000
}

class LocationTrackingManager @Inject constructor(@ApplicationContext private val context: Context) {
    @SuppressLint("MissingPermission")
    fun positions() = callbackFlow<Position?> {
        val manager = context.getSystemService(LocationManager::class.java)
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val heading = location.bearing.toDouble().takeIf { location.hasBearing() && location.hasSpeed() && location.speed >= 1f }
                trySend(Position(location.latitude, location.longitude,
                    if (location.hasAccuracy()) location.accuracy else Float.POSITIVE_INFINITY,
                    location.elapsedRealtimeNanos / 1_000_000, heading))
            }
            override fun onProviderDisabled(provider: String) { trySend(null) }
        }
        var registered = false
        if (fine || coarse) {
            val providers = if (fine) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER) else listOf(LocationManager.NETWORK_PROVIDER)
            for (provider in providers.filter { it in manager.allProviders }) {
                try {
                    manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
                    registered = true
                } catch (_: SecurityException) {
                    break
                } catch (_: IllegalArgumentException) {
                    // A provider can disappear between enumeration and registration.
                }
            }
        }
        if (!registered) trySend(null)
        awaitClose { if (registered) manager.removeUpdates(listener) }
    }
}

