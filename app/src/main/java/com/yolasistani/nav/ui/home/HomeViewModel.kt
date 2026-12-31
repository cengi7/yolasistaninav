package com.yolasistani.nav.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.data.location.DeviceLocation
import com.yolasistani.nav.di.ServiceLocator
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.RoutingMode
import com.yolasistani.nav.domain.model.ThemeMode
import com.yolasistani.nav.domain.model.TrafficSpan
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.repository.RouteRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private const val USER_LOCATION_PLACE_ID = "gps_current"

data class HomeUiState(
    val selectedVehicle: VehicleType = VehicleType.CAR,
    val profiles: Map<VehicleType, VehicleProfile> = VehicleType.values().associateWith { VehicleProfile.defaultFor(it) },
    val routingMode: RoutingMode = RoutingMode.ONLINE,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    /** Harita görünümü tercihi (Otomatik / Standart / Gece / Açık / Uydu / Arazi). */
    val mapStyle: MapStyle = MapStyle.AUTO,
    val origin: Place = DemoNetworkData.defaultOrigin,
    /** Uygulama açılışında hedef seçili değildir; rota ancak kullanıcı hedef seçince hesaplanır. */
    val destination: Place? = null,
    val searchQuery: String = "",
    val searchResults: List<Place> = emptyList(),
    val isSearching: Boolean = false,
    val showSearchResults: Boolean = false,
    val hazards: List<MapHazard> = DemoNetworkData.hazards,
    val routeResult: RouteResult? = null,
    val selectedRouteId: String? = null,
    val isCalculatingRoutes: Boolean = false,
    val statusMessage: String? = null,
    val showProfileSheet: Boolean = false,
    /** Telefondan alınan son GPS konumu (haritadaki mavi nokta). */
    val userLocation: LatLng? = null,
    val userAccuracyMeters: Float? = null,
    val locationPermissionGranted: Boolean = false,
    /** Android 12+ "Hassas konum" izni verildi mi? (Yaklaşık izinle GPS çok kaba olur.) */
    val preciseLocationGranted: Boolean = true,
    /** Konum servisi hiç başlatılamadıysa açıklama (konum kapalı / izin yok). */
    val locationError: String? = null,
    /** Kullanıcının "konumuma git" isteği / ilk GPS sabitlemesi: harita odağı bu anahtarla tetiklenir. */
    val userLocationFocusKey: Int = 0,
    /** Kullanıcı başlangıcı elle değiştirdiyse (rota takası / demo rotası) GPS başlangıcı ezmesin. */
    val originPinnedByUser: Boolean = false,
    /** Son seçilen hedefler (arama kutusu boşken ilk 5 olarak gösterilir). */
    val recentPlaces: List<Place> = emptyList(),
    /** Seçili rotanın trafik verisi alınıyor mu? (TomTom anahtarı yoksa hiç true olmaz.) */
    val isLoadingTraffic: Boolean = false,
    /** Trafik servisi yapılandırılmış ama veri alınamadıysa true (rota tek renk kalır). */
    val trafficUnavailable: Boolean = false,
    /** Başarılı her rota hesabında artar; haritanın yeni rotaya sığdırılması için kullanılır. */
    val routeVersion: Int = 0,
    /** Mevcut [routeResult]'ın hangi istek anahtarına ait olduğu (başarısız yeniden hesapta eski rota korunur). */
    val routeResultKey: String? = null
) {
    val profile: VehicleProfile
        get() = profiles[selectedVehicle] ?: VehicleProfile.defaultFor(selectedVehicle)

    /** Başlangıç noktası gerçek GPS konumu mu? */
    val originIsUserLocation: Boolean
        get() = origin.id == USER_LOCATION_PLACE_ID

    val selectedRoute: RouteOption?
        get() {
            val result = routeResult ?: return null
            return result.options.firstOrNull { it.id == selectedRouteId } ?: result.options.firstOrNull()
        }
}

class HomeViewModel : ViewModel() {

    private val settings = ServiceLocator.settingsRepository
    private val routingCoordinator = ServiceLocator.routingCoordinator
    private val hazardCoordinator = ServiceLocator.hazardCoordinator
    private val geocodingCoordinator = ServiceLocator.geocodingCoordinator

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var calculationGeneration = 0
    private var locationJob: Job? = null
    private var locationHintJob: Job? = null
    private var trafficJob: Job? = null
    private val trafficCache = mutableMapOf<String, List<TrafficSpan>>()

    /** Başlangıç ve hedefin bu mesafeden yakın olması "aynı nokta" sayılır. */
    private val samePointThresholdMeters = 40.0

    /** GPS başlangıcı bu mesafeden fazla değişince rota yeniden hesaplanır. */
    private val gpsRerouteThresholdMeters = 250.0

    companion object {
        /** Arama kutusu boşken gösterilen son arama sayısı. */
        const val RECENT_PLACE_DISPLAY_LIMIT = 5
    }

    init {
        viewModelScope.launch {
            val profiles = settings.observeProfiles().first()
            val vehicle = settings.observeSelectedVehicle().first()
            val mode = settings.observeRoutingMode().first()
            val theme = settings.observeThemeMode().first()
            val mapStyle = settings.observeMapStyle().first()
            _uiState.update {
                it.copy(
                    profiles = profiles,
                    selectedVehicle = vehicle,
                    routingMode = mode,
                    themeMode = theme,
                    mapStyle = mapStyle
                )
            }
            refreshHazards()
            calculateRoutes()
        }
        viewModelScope.launch {
            settings.observeProfiles().drop(1).collect { profiles ->
                _uiState.update { it.copy(profiles = profiles) }
            }
        }
        viewModelScope.launch {
            settings.observeSelectedVehicle().drop(1).collect { type ->
                _uiState.update { it.copy(selectedVehicle = type) }
            }
        }
        viewModelScope.launch {
            settings.observeRoutingMode().drop(1).collect { mode ->
                _uiState.update { it.copy(routingMode = mode) }
                refreshHazards()
                calculateRoutes()
            }
        }
        viewModelScope.launch {
            settings.observeThemeMode().drop(1).collect { mode ->
                _uiState.update { it.copy(themeMode = mode) }
            }
        }
        viewModelScope.launch {
            settings.observeMapStyle().drop(1).collect { style ->
                _uiState.update { it.copy(mapStyle = style) }
            }
        }
        viewModelScope.launch {
            settings.observeRecentPlaces().collect { recents ->
                _uiState.update { current ->
                    val next = current.copy(recentPlaces = recents)
                    // Arama kutusu boşken ve öneri listesi açıkken son aramalar anında güncellensin
                    if (next.searchQuery.isBlank() && next.showSearchResults) {
                        next.copy(searchResults = recents)
                    } else {
                        next
                    }
                }
            }
        }
        // Navigasyondan "Bitir" / kapat ile dönüldüğünde ana ekran yeni rota aramasına hazır olsun:
        // önceki hedef ve rota temizlenir, "Nereye gidiyoruz?" paneli görünür.
        viewModelScope.launch {
            var hadActiveNavigation = ServiceLocator.navigationSession.state.value.route != null
            ServiceLocator.navigationSession.state.collect { session ->
                val hasActive = session.route != null
                if (hadActiveNavigation && !hasActive) resetForNewSearch()
                hadActiveNavigation = hasActive
            }
        }
    }

    private fun resetForNewSearch() {
        calculationGeneration++
        trafficJob?.cancel()
        trafficCache.clear()
        _uiState.update { current ->
            current.copy(
                destination = null,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                showSearchResults = false,
                routeResult = null,
                selectedRouteId = null,
                isCalculatingRoutes = false,
                isLoadingTraffic = false,
                trafficUnavailable = false,
                statusMessage = null,
                originPinnedByUser = false,
                origin = if (current.userLocation != null) {
                    userPlace(current.userLocation, current.userAccuracyMeters, "GPS konumu")
                } else {
                    current.origin
                }
            )
        }
    }

    fun selectVehicle(type: VehicleType) {
        if (_uiState.value.selectedVehicle == type) return
        _uiState.update { it.copy(selectedVehicle = type, selectedRouteId = null) }
        viewModelScope.launch { settings.saveSelectedVehicle(type) }
        calculateRoutes()
    }

    fun updateProfile(profile: VehicleProfile) {
        _uiState.update { it.copy(profiles = it.profiles + (profile.type to profile)) }
        viewModelScope.launch { settings.saveProfile(profile) }
        if (profile.type == _uiState.value.selectedVehicle) {
            calculateRoutes()
        }
    }

    fun resetProfileToDefaults(type: VehicleType) {
        updateProfile(VehicleProfile.defaultFor(type))
    }

    fun setRoutingMode(mode: RoutingMode) {
        if (_uiState.value.routingMode == mode) return
        _uiState.update { it.copy(routingMode = mode) }
        viewModelScope.launch { settings.saveRoutingMode(mode) }
        refreshHazards()
        calculateRoutes()
    }

    fun toggleRoutingMode() {
        val next = if (_uiState.value.routingMode == RoutingMode.DEMO) RoutingMode.ONLINE else RoutingMode.DEMO
        setRoutingMode(next)
    }

    fun cycleThemeMode() {
        val next = when (_uiState.value.themeMode) {
            ThemeMode.AUTO -> ThemeMode.DAY
            ThemeMode.DAY -> ThemeMode.NIGHT
            ThemeMode.NIGHT -> ThemeMode.AUTO
        }
        _uiState.update { it.copy(themeMode = next) }
        viewModelScope.launch { settings.saveThemeMode(next) }
    }

    /** Harita görünümü tercihini değiştirir (otomatik / standart / gece / açık / uydu / arazi). */
    fun setMapStyle(style: MapStyle) {
        if (_uiState.value.mapStyle == style) return
        _uiState.update { it.copy(mapStyle = style) }
        viewModelScope.launch { settings.saveMapStyle(style) }
    }

    fun setProfileSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showProfileSheet = visible) }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query, showSearchResults = true) }
        searchJob?.cancel()
        if (query.isBlank()) {
            // Boş kutu: son aranan hedefler (en fazla 5)
            _uiState.update {
                it.copy(searchResults = it.recentPlaces.take(RECENT_PLACE_DISPLAY_LIMIT), isSearching = false)
            }
            return
        }
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            delay(450)
            // Yazılan metin için yalnızca gerçek harita sonuçları (Nominatim); kullanıcının konumuna yakın olanlar önce
            val results = runCatching {
                geocodingCoordinator.search(query, _uiState.value.userLocation)
            }.getOrDefault(emptyList())
            _uiState.update { current ->
                // Bu arada sorgu değiştiyse eski sonucu yazma
                if (current.searchQuery == query) current.copy(searchResults = results, isSearching = false) else current
            }
        }
    }

    /** Arama çubuğuna dokunulduğunda öneri listesini getirir: kutu boşsa son aranan 5 hedef. */
    fun onSearchFocused() {
        _uiState.update {
            it.copy(
                showSearchResults = true,
                searchResults = if (it.searchQuery.isBlank()) {
                    it.recentPlaces.take(RECENT_PLACE_DISPLAY_LIMIT)
                } else {
                    it.searchResults
                }
            )
        }
    }

    fun closeSearchResults() {
        _uiState.update { it.copy(showSearchResults = false) }
    }

    fun clearSearchQuery() {
        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = "", searchResults = emptyList(), isSearching = false) }
    }

    fun selectDestination(place: Place) {
        _uiState.update {
            it.copy(
                destination = place,
                searchQuery = "",
                searchResults = emptyList(),
                showSearchResults = false,
                routeResult = null,
                selectedRouteId = null,
                statusMessage = null
            )
        }
        // Aranan/seçilen hedefler "son aramalar" listesine eklenir (haritaya uzun basma seçimleri hariç)
        if (!place.id.startsWith("map_")) {
            viewModelScope.launch { runCatching { settings.addRecentPlace(place) } }
        }
        calculateRoutes()
    }

    /** Haritada uzun basılan noktayı hedef yapar. */
    fun onMapLongPress(point: LatLng) {
        val place = Place(
            id = String.format(Locale.US, "map_%.5f_%.5f", point.lat, point.lng),
            name = "Harita Seçimi",
            subtitle = String.format(Locale.US, "Seçilen konum: %.5f, %.5f", point.lat, point.lng),
            position = point,
            nodeId = null
        )
        selectDestination(place)
    }

    // ------------------------------------------------------------------
    // Telefonun gerçek konumu (GPS)
    // ------------------------------------------------------------------

    /** Konum izni sonucu Composable'dan bildirilir; izin verildiyse takip başlar. */
    fun onLocationPermission(granted: Boolean, precise: Boolean = granted) {
        val state = _uiState.value
        if (state.locationPermissionGranted == granted && state.preciseLocationGranted == precise && locationJob?.isActive == true) return
        _uiState.update { it.copy(locationPermissionGranted = granted, preciseLocationGranted = precise) }
        when {
            granted && !precise -> {
                // Android 12+: kullanıcı "Yaklaşık" konumu seçtiyse konum gelir ama kilometrelerce sapabilir
                startUserLocationTracking()
                _uiState.update {
                    it.copy(statusMessage = "Konum izni \"Yaklaşık\" seçili. Doğru başlangıç için izin penceresinde \"Hassas konum\"u seçin.")
                }
            }
            granted -> startUserLocationTracking()
            state.userLocation == null -> _uiState.update {
                it.copy(statusMessage = "Konum izni verilmedi. Gerçek konumunuz için izin verin veya Demo rotasını kullanın.")
            }
        }
    }

    /** "Konumuma git": sabitleme varsa haritayı oraya getirir; yoksa anında taze sabitleme ister. */
    fun focusOnUser() {
        val state = _uiState.value
        if (state.userLocation != null) {
            _uiState.update { it.copy(userLocationFocusKey = it.userLocationFocusKey + 1) }
            return
        }
        if (!state.locationPermissionGranted) {
            _uiState.update { it.copy(statusMessage = "Konum izni verilmedi. Haritayı konumunuza getirmek için izin verin.") }
            return
        }
        val refreshing = runCatching { ServiceLocator.locationTracker.refresh() }.getOrDefault(false)
        _uiState.update {
            it.copy(
                statusMessage = if (refreshing) {
                    "Konumunuz aranıyor… sabitlenince harita oraya gidecek ve rota oradan başlayacak."
                } else {
                    "Konum servisi kapalı görünüyor. Telefon ayarlarından Konum'u açın."
                }
            )
        }
    }

    private fun startUserLocationTracking() {
        val tracker = ServiceLocator.locationTracker
        val started = runCatching { tracker.start() }.getOrDefault(false)
        if (!started) {
            _uiState.update {
                it.copy(
                    locationError = "Konum servisi kapalı görünüyor.",
                    statusMessage = "Konum servisi kapalı görünüyor. Telefon ayarlarından Konum (GPS)'i açın."
                )
            }
            return
        }
        _uiState.update { it.copy(locationError = null) }
        if (locationJob?.isActive != true) {
            locationJob = viewModelScope.launch {
                tracker.location.collect { fix -> if (fix != null) applyUserLocation(fix) }
            }
        }
        startLocationHintTimer()
    }

    /** Uzun süre sabitleme gelmezse telefonda yapılması gerekenleri kullanıcıya hatırlatır. */
    private fun startLocationHintTimer() {
        locationHintJob?.cancel()
        locationHintJob = viewModelScope.launch {
            delay(15_000L)
            if (_uiState.value.userLocation != null) return@launch
            // Bir kez daha taze sabitleme dene
            runCatching { ServiceLocator.locationTracker.refresh() }
            delay(10_000L)
            if (_uiState.value.userLocation == null) {
                _uiState.update {
                    it.copy(
                        statusMessage = "GPS hâlâ sabitlenmedi. Bina içindeyseniz: telefon Ayarlar → Konum → \"Google Konum Doğruluğu / Wi-Fi ile tarama\" seçeneğini açın; ya da pencere kenarına / açık alana çıkın."
                    )
                }
            }
        }
    }

    private fun applyUserLocation(fix: DeviceLocation) {
        val state = _uiState.value
        val previous = state.userLocation
        val firstFix = previous == null
        val movedMeters = previous?.distanceMetersTo(fix.position) ?: Double.MAX_VALUE
        val accuracyImprovement = (state.userAccuracyMeters ?: Float.MAX_VALUE) - (fix.accuracyMeters ?: Float.MAX_VALUE)
        if (!firstFix && movedMeters > 5_000.0 && (fix.accuracyMeters ?: 0f) > 1_000f) return

        val ageSeconds = ((System.currentTimeMillis() - fix.timeMillis) / 1000L).coerceAtLeast(0L)
        val ageText = when {
            ageSeconds >= 3600 -> "Son bilinen konum (${ageSeconds / 3600} saat önce)"
            ageSeconds >= 120 -> "Son bilinen konum (${ageSeconds / 60} dk önce)"
            else -> "GPS konumu"
        }
        val newOrigin = userPlace(fix.position, fix.accuracyMeters, ageText)
        val adoptsAsOrigin = !state.originPinnedByUser

        _uiState.update { current ->
            current.copy(
                userLocation = fix.position,
                userAccuracyMeters = fix.accuracyMeters,
                locationError = null,
                origin = if (adoptsAsOrigin) newOrigin else current.origin,
                userLocationFocusKey = if (firstFix) current.userLocationFocusKey + 1 else current.userLocationFocusKey
            )
        }
        if (adoptsAsOrigin && (firstFix || movedMeters > gpsRerouteThresholdMeters || accuracyImprovement > 80f)) {
            calculateRoutes()
        }
    }

    private fun userPlace(position: LatLng, accuracyMeters: Float?, subtitlePrefix: String): Place = Place(
        id = USER_LOCATION_PLACE_ID,
        name = "Mevcut Konumum",
        subtitle = buildString {
            append(subtitlePrefix)
            accuracyMeters?.let { append(" • doğruluk ±${it.roundToInt()} m") }
        },
        position = position,
        nodeId = null
    )

    fun swapOriginAndDestination() {
        val state = _uiState.value
        val dest = state.destination ?: return
        _uiState.update {
            it.copy(
                origin = dest,
                destination = state.origin,
                originPinnedByUser = true,
                routeResult = null,
                selectedRouteId = null,
                statusMessage = null
            )
        }
        calculateRoutes()
    }

    fun resetToDemoRoute() {
        _uiState.update {
            it.copy(
                origin = DemoNetworkData.defaultOrigin,
                destination = DemoNetworkData.defaultDestination,
                originPinnedByUser = true,
                searchQuery = "",
                searchResults = emptyList(),
                showSearchResults = false,
                routeResult = null,
                selectedRouteId = null,
                statusMessage = null
            )
        }
        calculateRoutes()
    }

    fun clearDestination() {
        _uiState.update {
            it.copy(
                destination = null,
                routeResult = null,
                selectedRouteId = null,
                statusMessage = null
            )
        }
    }

    fun selectRoute(routeId: String) {
        _uiState.update { it.copy(selectedRouteId = routeId) }
        requestTrafficForSelectedRoute()
    }

    fun refreshHazards() {
        val mode = _uiState.value.routingMode
        viewModelScope.launch {
            val list = runCatching { hazardCoordinator.getHazards(mode) }.getOrDefault(DemoNetworkData.hazards)
            _uiState.update { it.copy(hazards = list) }
        }
    }

    fun calculateRoutes() {
        val state = _uiState.value
        val destination = state.destination ?: return
        val profile = state.profile
        val useDemoNodes = state.routingMode == RoutingMode.DEMO
        // Aynı hedef + araç + mod için yapılan yeniden hesap başarısız olursa mevcut rota korunur.
        val requestKey = "${destination.id}|${state.selectedVehicle.name}|${profile.hashCode()}|${state.routingMode.name}"

        calculationGeneration++
        val generation = calculationGeneration
        trafficJob?.cancel()
        _uiState.update { it.copy(isLoadingTraffic = false, trafficUnavailable = false) }

        // Başlangıç ve hedef aynı yerdeyse 0 metrelik "varış" rotası üretmek yerine kullanıcıyı uyar.
        if (state.origin.position.distanceMetersTo(destination.position) < samePointThresholdMeters) {
            _uiState.update {
                it.copy(
                    isCalculatingRoutes = false,
                    routeResult = RouteResult(
                        options = emptyList(),
                        recommendedId = null,
                        notice = "Başlangıç ve hedef aynı noktada görünüyor. Lütfen farklı bir hedef seçin.",
                        source = RouteSource.DEMO
                    ),
                    selectedRouteId = null,
                    statusMessage = null
                )
            }
            return
        }

        val request = RouteRequest(
            origin = state.origin.position,
            destination = destination.position,
            originName = state.origin.name,
            destinationName = destination.name,
            profile = profile,
            originNodeId = if (useDemoNodes) state.origin.nodeId else null,
            destinationNodeId = if (useDemoNodes) destination.nodeId else null
        )

        _uiState.update { it.copy(isCalculatingRoutes = true, statusMessage = null) }

        viewModelScope.launch {
            val result = runCatching {
                routingCoordinator.calculateRoutes(request, state.routingMode)
            }.getOrElse { error ->
                RouteResult(
                    options = emptyList(),
                    recommendedId = null,
                    notice = "Rota hesaplanamadı. İnternet bağlantınızı kontrol edip \"Tekrar Dene\"ye basın.",
                    source = if (state.routingMode == RoutingMode.DEMO) RouteSource.DEMO else RouteSource.LIVE
                )
            }
            if (generation != calculationGeneration) return@launch
            _uiState.update { current ->
                val keepPrevious = result.options.isEmpty() &&
                    current.routeResult?.options?.isNotEmpty() == true &&
                    current.routeResultKey == requestKey
                if (keepPrevious) {
                    // Yolda giderken (GPS değişimiyle) yapılan yeniden hesap başarısız oldu: mevcut rota korunur,
                    // böylece navigasyon/rota bir anda kaybolmaz.
                    current.copy(
                        isCalculatingRoutes = false,
                        statusMessage = "Rota güncellenemedi (bağlantı sorunu). Mevcut rota kullanılmaya devam ediyor."
                    )
                } else {
                    current.copy(
                        isCalculatingRoutes = false,
                        routeResult = result,
                        selectedRouteId = result.recommendedId ?: result.options.firstOrNull()?.id,
                        routeVersion = if (result.options.isNotEmpty()) current.routeVersion + 1 else current.routeVersion,
                        routeResultKey = if (result.options.isNotEmpty()) requestKey else current.routeResultKey,
                        statusMessage = result.notice
                            ?: if (result.options.isEmpty()) "Bu araç profili için güvenli rota bulunamadı." else null
                    )
                }
            }
            if (result.options.isNotEmpty()) {
                trafficCache.clear()
                requestTrafficForSelectedRoute()
            }
        }
    }

    /**
     * Seçili rotanın trafik akış renklerini getirir (TomTom). Anahtar yoksa hiçbir istek yapılmaz
     * ve rota mavi kalır; veri yalnızca seçili rota için istenir, sonuç rotaya eklenir.
     */
    private fun requestTrafficForSelectedRoute() {
        val repository = ServiceLocator.trafficRepository
        if (!repository.isConfigured) return
        val state = _uiState.value
        val route = state.selectedRoute ?: return
        val key = trafficKey(route)
        val cached = trafficCache[key]
        if (cached != null) {
            _uiState.update { it.copy(trafficUnavailable = cached.isEmpty()) }
            applyTrafficSpans(route.id, cached)
            return
        }
        trafficJob?.cancel()
        val generation = calculationGeneration
        trafficJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTraffic = true, trafficUnavailable = false) }
            val spans = runCatching { repository.getTraffic(route.polyline) }.getOrDefault(emptyList())
            if (generation != calculationGeneration) return@launch
            trafficCache[key] = spans
            _uiState.update { it.copy(isLoadingTraffic = false, trafficUnavailable = spans.isEmpty()) }
            applyTrafficSpans(route.id, spans)
        }
    }

    private fun trafficKey(route: RouteOption): String {
        val first = route.polyline.firstOrNull()
        val last = route.polyline.lastOrNull()
        return "${route.id}|${route.polyline.size}|$first|$last"
    }

    private fun applyTrafficSpans(routeId: String, spans: List<TrafficSpan>) {
        _uiState.update { current ->
            val result = current.routeResult ?: return@update current
            val updatedOptions = result.options.map { option ->
                if (option.id == routeId) option.copy(trafficSpans = spans) else option
            }
            current.copy(routeResult = result.copy(options = updatedOptions))
        }
    }

    /** Seçili rotayı gerçek GPS navigasyon oturumuna koyar. Rota yoksa false döner. */
    fun prepareNavigation(): Boolean {
        val state = _uiState.value
        val route = state.selectedRoute ?: return false
        val destination = state.destination ?: return false
        ServiceLocator.navigationSession.start(
            route = route,
            profile = state.profile,
            destinationName = destination.name,
            simulate = false
        )
        return true
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
