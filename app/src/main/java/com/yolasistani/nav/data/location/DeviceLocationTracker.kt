package com.yolasistani.nav.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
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
 * Telefonun gerçek konumunu sağlar.
 *
 * Birincil yol: Google Play Services **Fused Location Provider** (GPS + Wi-Fi + baz istasyonu birleşimi;
 * bina içinde ve soğuk başlangıçta çok daha hızlı/hassas sabitleme yapar, "Yaklaşık" izinle de çalışır).
 * Play Services yoksa veya başlatılamazsa yedek olarak Android [LocationManager] (GPS + ağ sağlayıcıları)
 * kullanılır. İki kaynak da aynı [location] akışına yazar.
 */
class DeviceLocationTracker(context: Context) {

    private val appContext: Context = context.applicationContext
    private val manager: LocationManager? = appContext.getSystemService(LocationManager::class.java)

    private val _location = MutableStateFlow<DeviceLocation?>(null)
    val location: StateFlow<DeviceLocation?> = _location.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    private var listener: LocationListener? = null
    private var fusedClient: FusedLocationProviderClient? = null
    private var fusedCallback: LocationCallback? = null

    /** İzin varsa ve en az bir konum kaynağı başlatılabildiyse true döner. */
    fun start(): Boolean {
        if (!hasLocationPermission()) return false
        val fusedStarted = startFused()
        val classicStarted = startClassic()
        val started = fusedStarted || classicStarted
        _isTracking.value = started
        return started
    }

    /**
     * Yeni ve hızlı bir sabitleme denemesi tetikler ("konumuma git" düğmesi veya uzun süre sabitlenmeyince).
     * Son bilinen konumu (2 saate kadar eski) hemen yayınlar; taze konum gelince onunla değiştirir.
     */
    fun refresh(): Boolean {
        if (!hasLocationPermission()) return false
        val fused = requestFreshFused()
        scanLastKnownClassic()
        if (!fused && !hasEnabledClassicProvider()) return false
        return true
    }

    fun stop() {
        stopFused()
        stopClassic()
        _isTracking.value = false
    }

    // ------------------------------------------------------------------
    // Fused Location Provider (Play Services)
    // ------------------------------------------------------------------

    @SuppressLint("MissingPermission")
    private fun startFused(): Boolean {
        if (fusedCallback != null) return true
        return try {
            val client = LocationServices.getFusedLocationProviderClient(appContext)
            fusedClient = client

            // 1) Son bilinen konum + 2) beklemeden taze sabitleme istekleri
            requestFreshFused()

            // 3) Sürekli yüksek doğruluklu güncellemeler; asenkron hata olursa LocationManager devam eder
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
                .setMinUpdateIntervalMillis(1_000L)
                .setMinUpdateDistanceMeters(1f)
                .setMaxUpdateDelayMillis(2_000L)
                .setWaitForAccurateLocation(false)
                .build()
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val locations = result.locations
                    if (locations.isEmpty()) {
                        result.lastLocation?.let { publish(it) }
                    } else {
                        locations.forEach { publish(it) }
                    }
                }
            }
            fusedCallback = callback
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { /* yedek yol (LocationManager) zaten çalışıyor */ }
            true
        } catch (t: Throwable) {
            // Play Services yok (ör. Huawei) veya sınıf bulunamadı: yedek yol devralır
            fusedCallback = null
            fusedClient = null
            false
        }
    }

    /** Play Services üzerinden son bilinen konumu ve iki farklı öncelikte anlık sabitleme ister. */
    private fun requestFreshFused(): Boolean {
        val client = fusedClient ?: return false
        var requested = false
        runCatching {
            client.lastLocation.addOnSuccessListener { location -> publishLastKnown(location) }
            requested = true
        }
        runCatching {
            // Yüksek doğruluk: GPS/Wi-Fi birleşimi
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { location -> location?.let { publish(it) } }
            requested = true
        }
        runCatching {
            // Düşük güç: yalnızca Wi-Fi/baz istasyonu — GPS sabitleyemese bile iç mekânda saniyeler içinde dönebilir
            client.getCurrentLocation(Priority.PRIORITY_LOW_POWER, CancellationTokenSource().token)
                .addOnSuccessListener { location -> location?.let { publish(it) } }
            requested = true
        }
        return requested
    }

    private fun stopFused() {
        val callback = fusedCallback ?: return
        runCatching { fusedClient?.removeLocationUpdates(callback) }
        fusedCallback = null
    }

    // ------------------------------------------------------------------
    // Android LocationManager (yedek / GPS sağlayıcı)
    // ------------------------------------------------------------------

    private fun hasEnabledClassicProvider(): Boolean {
        val lm = manager ?: return false
        return CLASSIC_PROVIDERS.any { provider ->
            runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        }
    }

    /** GPS / ağ / pasif sağlayıcıların son bilinen konumlarını (en yeniden eskiye) yayınlar. */
    @SuppressLint("MissingPermission")
    private fun scanLastKnownClassic() {
        val lm = manager ?: return
        val now = System.currentTimeMillis()
        CLASSIC_PROVIDERS
            .filter { provider -> runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false) }
            .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            .filter { now - it.time in -60_000L..MAX_LAST_KNOWN_AGE_MS }
            .sortedByDescending { it.time }
            .forEach { publishLastKnown(it) }
    }

    @SuppressLint("MissingPermission")
    private fun startClassic(): Boolean {
        val lm = manager ?: return false
        if (listener != null) return true
        val providers = CLASSIC_PROVIDERS.filter { provider ->
            runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (providers.isEmpty()) return false

        // Son bilinen konumla anında başlangıç değeri
        scanLastKnownClassic()

        val newListener = LocationListener { location -> publish(location) }
        listener = newListener
        var registered = false
        providers.forEach { provider ->
            runCatching {
                lm.requestLocationUpdates(provider, 1_000L, 1f, newListener)
                registered = true
            }
        }
        if (!registered) listener = null
        return registered
    }

    private fun stopClassic() {
        val active = listener ?: return
        runCatching { manager?.removeUpdates(active) }
        listener = null
    }

    // ------------------------------------------------------------------
    // Ortak yayın
    // ------------------------------------------------------------------

    /**
     * Son bilinen (muhtemelen eski) konumu yayınlar: canlı bir sabitleme gelene kadar başlangıç noktası
     * "Taksim" gibi alakasız bir yer olmasın diye en fazla [MAX_LAST_KNOWN_AGE_MS] eski kayıt kabul edilir.
     * Zaten canlı bir konum varsa eski kayıt onun üzerine yazılmaz.
     */
    private fun publishLastKnown(location: Location?) {
        if (location == null) return
        val age = System.currentTimeMillis() - location.time
        if (age > MAX_LAST_KNOWN_AGE_MS) return
        val current = _location.value
        if (current != null && age > 60_000L) return
        publish(location)
    }

    private fun publish(location: Location) {
        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        val current = _location.value
        val candidate = LatLng(location.latitude, location.longitude)
        // Elimizde daha iyi bir konum varken gelen çok kaba ağ konumunu (aynı bölgede) yoksay.
        if (current != null && accuracy != null) {
            val currentAccuracy = current.accuracyMeters ?: Float.MAX_VALUE
            if (accuracy > 500f && accuracy > currentAccuracy * 2f &&
                current.position.distanceMetersTo(candidate) < accuracy
            ) {
                return
            }
        }
        _location.value = DeviceLocation(
            position = candidate,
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

    companion object {
        private val CLASSIC_PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        /** Son bilinen konumun kabul edilecek en fazla yaşı (2 saat). */
        const val MAX_LAST_KNOWN_AGE_MS = 2 * 60 * 60 * 1000L
    }
}
