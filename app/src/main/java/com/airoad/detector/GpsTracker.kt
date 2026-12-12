package com.airoad.detector

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.util.Locale

/** GPS speed, heading, trip distance and (best effort) street name. */
class GpsTracker(private val ctx: Context) : LocationListener {

    var speedKmh by mutableFloatStateOf(0f)
        private set
    var maxKmh by mutableFloatStateOf(0f)
        private set
    var heading by mutableStateOf("N")
        private set
    var locked by mutableStateOf(false)
        private set
    var accuracy by mutableFloatStateOf(0f)
        private set
    var tripKm by mutableDoubleStateOf(0.0)
        private set
    var tripSeconds by mutableLongStateOf(0L)
        private set
    var street by mutableStateOf("")
        private set
    var lat by mutableStateOf<Double?>(null)
        private set
    var lon by mutableStateOf<Double?>(null)
        private set

    /** Plain copies for background threads. */
    @Volatile var curLat: Double? = null
    @Volatile var curLon: Double? = null
    @Volatile var curSpeedKmh: Float = 0f

    private var started = false
    private var last: Location? = null
    private var startMs = 0L
    private var lastGeoMs = 0L
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) return
        try {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (LocationManager.GPS_PROVIDER in lm.allProviders) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
                started = true
            }
        } catch (_: Throwable) { }
    }

    fun stop() {
        runCatching { (ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(this) }
        started = false
    }

    override fun onLocationChanged(location: Location) {
        locked = true
        lat = location.latitude; lon = location.longitude
        curLat = location.latitude; curLon = location.longitude
        accuracy = location.accuracy
        val kmh = if (location.hasSpeed()) location.speed * 3.6f else 0f
        speedKmh = if (kmh < 1f) 0f else kmh
        curSpeedKmh = speedKmh
        if (speedKmh > maxKmh) maxKmh = speedKmh
        if (location.hasBearing() && speedKmh > 3f) heading = compass(location.bearing)

        val prev = last
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        if (prev != null && location.accuracy < 30f) {
            val d = prev.distanceTo(location)
            if (d > 3f) { tripKm += d / 1000.0; last = location }
        } else if (prev == null) last = location
        tripSeconds = (SystemClock.elapsedRealtime() - startMs) / 1000

        val now = SystemClock.elapsedRealtime()
        if (now - lastGeoMs > 30_000) { lastGeoMs = now; geocode(location.latitude, location.longitude) }
    }

    private fun compass(b: Float): String {
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[(((b + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)]
    }

    private fun geocode(lat: Double, lon: Double) {
        Thread {
            try {
                if (!Geocoder.isPresent()) return@Thread
                @Suppress("DEPRECATION")
                val list = Geocoder(ctx, Locale("ms", "MY")).getFromLocation(lat, lon, 1)
                val a = list?.firstOrNull() ?: return@Thread
                val txt = listOfNotNull(a.thoroughfare ?: a.featureName, a.subLocality ?: a.locality, a.adminArea)
                    .distinct().joinToString(", ")
                main.post { street = txt }
            } catch (_: Throwable) { }
        }.start()
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
