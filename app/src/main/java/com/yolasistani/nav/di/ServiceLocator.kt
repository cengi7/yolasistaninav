package com.yolasistani.nav.di

import android.content.Context
import com.yolasistani.nav.data.GeocodingCoordinator
import com.yolasistani.nav.data.HazardCoordinator
import com.yolasistani.nav.data.RoutingCoordinator
import com.yolasistani.nav.data.geocoding.DemoGeocodingRepository
import com.yolasistani.nav.data.geocoding.NominatimGeocodingRepository
import com.yolasistani.nav.data.geocoding.PhotonGeocodingRepository
import com.yolasistani.nav.data.geocoding.SmartGeocodingRepository
import com.yolasistani.nav.data.hazards.DemoHazardRepository
import com.yolasistani.nav.data.hazards.OverpassHazardRepository
import com.yolasistani.nav.data.location.DeviceLocationTracker
import com.yolasistani.nav.data.profile.DataStoreSettingsRepository
import com.yolasistani.nav.data.remote.LiveRoutingRepository
import com.yolasistani.nav.data.routing.DemoRoutingRepository
import com.yolasistani.nav.data.traffic.TomTomTrafficRepository
import com.yolasistani.nav.data.tts.TtsManager
import com.yolasistani.nav.domain.engine.ConstraintAvoidanceEngine
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.repository.GeocodingRepository
import com.yolasistani.nav.domain.repository.SettingsRepository
import com.yolasistani.nav.domain.repository.TrafficRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Aktif navigasyon oturumu: seçilen rota ve araç profili ekranlar arasında buradan paylaşılır. */
data class NavigationSessionState(
    val route: RouteOption? = null,
    val profile: VehicleProfile? = null,
    val destinationName: String = "",
    val startSimulation: Boolean = true
)

class NavigationSession {
    private val _state = MutableStateFlow(NavigationSessionState())
    val state: StateFlow<NavigationSessionState> = _state.asStateFlow()

    fun start(route: RouteOption, profile: VehicleProfile, destinationName: String, simulate: Boolean) {
        _state.value = NavigationSessionState(
            route = route,
            profile = profile,
            destinationName = destinationName,
            startSimulation = simulate
        )
    }

    fun clear() {
        _state.value = NavigationSessionState()
    }
}

/**
 * Manuel bağımlılık enjeksiyonu (Service Locator).
 * Uygulama açılışında [init] çağrılır; tüm ViewModel'lar bağımlılıklarını buradan alır.
 */
object ServiceLocator {

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun requireContext(): Context =
        appContext ?: throw IllegalStateException("ServiceLocator.init() çağrılmadı")

    val engine: ConstraintAvoidanceEngine by lazy { ConstraintAvoidanceEngine() }

    val settingsRepository: SettingsRepository by lazy { DataStoreSettingsRepository(requireContext()) }

    val demoRoutingRepository: DemoRoutingRepository by lazy { DemoRoutingRepository(engine) }

    val liveRoutingRepository: LiveRoutingRepository by lazy { LiveRoutingRepository() }

    val demoGeocoding: GeocodingRepository by lazy { DemoGeocodingRepository() }

    val nominatimGeocoding: GeocodingRepository by lazy { NominatimGeocodingRepository() }

    val photonGeocoding: GeocodingRepository by lazy { PhotonGeocodingRepository() }

    /** Photon + Nominatim sonuçlarını birleştirip Türkçe'ye duyarlı biçimde puanlayan akıllı arama. */
    val smartGeocoding: GeocodingRepository by lazy { SmartGeocodingRepository(photonGeocoding, nominatimGeocoding) }

    val routingCoordinator: RoutingCoordinator by lazy {
        RoutingCoordinator(demoRoutingRepository, liveRoutingRepository)
    }

    val hazardCoordinator: HazardCoordinator by lazy {
        HazardCoordinator(DemoHazardRepository(), OverpassHazardRepository())
    }

    val geocodingCoordinator: GeocodingCoordinator by lazy {
        GeocodingCoordinator(demoGeocoding, smartGeocoding)
    }

    val ttsManager: TtsManager by lazy { TtsManager(requireContext()) }

    val navigationSession: NavigationSession by lazy { NavigationSession() }

    /** Telefonun gerçek GPS/konum konumu (ana ekranda başlangıç noktası olur). */
    val locationTracker: DeviceLocationTracker by lazy { DeviceLocationTracker(requireContext()) }

    /** Rota çizgisini gerçek trafik akışına göre renklendiren veri kaynağı (TomTom; anahtar yoksa pasif). */
    val trafficRepository: TrafficRepository by lazy { TomTomTrafficRepository() }
}
