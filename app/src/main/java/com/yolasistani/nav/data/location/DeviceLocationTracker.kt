package com.yolasistani.nav.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.yolasistani.nav.domain.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Telefondan gelen anlık konum bilgisi. */
data class DeviceLocation(
    val position: LatLng,
    val accuracyMeters: Float?,
    val bearingDegrees: Float?,
    val speedMps: Float?,
    val provider: String,
    val timeMillis: Long
)

/**
 * Google Play Services gerektirmeyen, yalnızca Android [LocationManager] üzerinden
 * çalışan konum izleyici. GPS ve ağ sağlayıcılarından gelen güncellemeleri
 * [location] akışına yazar. Konum izni verilmemişse veya konum kapalıysa [start] false döner.
 */
class DeviceLocationTracker(context: Context) {

    private val appContext: Context = context.applicationContext
    private val manager: LocationManager? = appContext.getSystemService(LocationManager::class.java)

    private val _location = MutableStateFlow<DeviceLocation?>(null)
    val location: StateFlow<DeviceLocation?> = _location.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    private var listener: LocationListener? = null

    /** İzin varsa ve en az bir konum sağlayıcısı açıksa dinlemeyi başlatır. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!hasLocationPermission()) return false
        val lm = manager ?: return false
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { provider -> runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false) }
        if (providers.isEmpty()) return false
        if (_isTracking.value && listener != null) return true

        // İlk sonucu beklemeden son bilinen konumu kullan (10 dakikadan eski değilse).
        val now = System.currentTimeMillis()
        val lastKnown = providers
            .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            .filter { now - it.time in 0..(10 * 60_000L) }
            .maxByOrNull { it.time }
        if (lastKnown != null && _location.value == null) {
            publish(lastKnown)
        }

        stop()
        val newListener = LocationListener { location -> publish(location) }
        listener = newListener
        var registered = false
        providers.forEach { provider ->
            runCatching {
                lm.requestLocationUpdates(provider, 1_000L, 1f, newListener)
                registered = true
            }
        }
        _isTracking.value = registered
        return registered
    }

    fun stop() {
        val active = listener ?: return
        runCatching { manager?.removeUpdates(active) }
        listener = null
        _isTracking.value = false
    }

    private fun publish(location: Location) {
        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        val current = _location.value
        // Elimizde daha iyi bir konum varken gelen çok kaba ağ konumunu (aynı bölgede) yoksay.
        if (current != null && accuracy != null) {
            val currentAccuracy = current.accuracyMeters ?: Float.MAX_VALUE
            val candidate = LatLng(location.latitude, location.longitude)
            if (accuracy > 500f && accuracy > currentAccuracy * 2f &&
                current.position.distanceMetersTo(candidate) < accuracy
            ) {
                return
            }
        }
        _location.value = DeviceLocation(
            position = LatLng(location.latitude, location.longitude),
            accuracyMeters = accuracy,
            bearingDegrees = if (location.hasBearing()) location.bearing else null,
            speedMps = if (location.hasSpeed()) location.speed else null,
            provider = location.provider.orEmpty(),
            timeMillis = location.time
        )
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }
}
