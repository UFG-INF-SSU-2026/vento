package com.vento.despensa.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import java.time.Instant

/**
 * Phone sensor: location (GPS and network provider). It listens only while [start] was called and not
 * [stop], and the app calls them with the screen: no background tracking, to save energy and limit
 * the personal data collected.
 */
class LocationReporter(private val context: Context, private val onSample: (LocationSample) -> Unit) {

    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var started = false

    private val listener = LocationListener { location: Location ->
        onSample(LocationSample(location.latitude, location.longitude,
            if (location.hasAccuracy()) location.accuracy.toDouble() else 9999.0,
            Instant.ofEpochMilli(location.time.takeIf { it > 0 } ?: System.currentTimeMillis())))
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start() {
        if (started || !hasPermission()) return
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (manager.isProviderEnabled(provider)) {
                manager.requestLocationUpdates(provider, UPDATE_INTERVAL_MS, MIN_DISTANCE_METERS, listener, Looper.getMainLooper())
                manager.getLastKnownLocation(provider)?.let { listener.onLocationChanged(it) }
            }
        }
        started = true
    }

    fun stop() {
        if (!started) return
        manager.removeUpdates(listener)
        started = false
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 30_000L
        const val MIN_DISTANCE_METERS = 20f
    }
}
