package com.yolasistani.nav.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.di.ServiceLocator
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.RoutingMode
import com.yolasistani.nav.domain.model.ThemeMode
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

data class HomeUiState(
    val selectedVehicle: VehicleType = VehicleType.CAR,
    val profiles: Map<VehicleType, VehicleProfile> = VehicleType.values().associateWith { VehicleProfile.defaultFor(it) },
    val routingMode: RoutingMode = RoutingMode.DEMO,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val origin: Place = DemoNetworkData.defaultOrigin,
    val destination: Place? = DemoNetworkData.defaultDestination,
    val searchQuery: String = "",
    val searchResults: List<Place> = emptyList(),
    val isSearching: Boolean = false,
    val showSearchResults: Boolean = false,
    val hazards: List<MapHazard> = DemoNetworkData.hazards,
    val routeResult: RouteResult? = null,
    val selectedRouteId: String? = null,
    val isCalculatingRoutes: Boolean = false,
    val statusMessage: String? = null,
    val showProfileSheet: Boolean = false
) {
    val profile: VehicleProfile
        get() = profiles[selectedVehicle] ?: VehicleProfile.defaultFor(selectedVehicle)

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

    init {
        viewModelScope.launch {
            val profiles = settings.observeProfiles().first()
            val vehicle = settings.observeSelectedVehicle().first()
            val mode = settings.observeRoutingMode().first()
            val theme = settings.observeThemeMode().first()
            _uiState.update {
                it.copy(
                    profiles = profiles,
                    selectedVehicle = vehicle,
                    routingMode = mode,
                    themeMode = theme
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

    fun setProfileSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showProfileSheet = visible) }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query, showSearchResults = true) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            delay(300)
            val results = runCatching {
                geocodingCoordinator.search(query, _uiState.value.routingMode)
            }.getOrDefault(emptyList())
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    /** Arama çubuğuna dokunulduğunda öneri listesini getirir. */
    fun onSearchFocused() {
        _uiState.update { it.copy(showSearchResults = true) }
        if (_uiState.value.searchQuery.isBlank()) {
            viewModelScope.launch {
                val results = runCatching {
                    geocodingCoordinator.search("", _uiState.value.routingMode)
                }.getOrDefault(emptyList())
                _uiState.update { current ->
                    if (current.showSearchResults) current.copy(searchResults = results) else current
                }
            }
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
        calculateRoutes()
    }

    /** Haritada uzun basılan noktayı hedef yapar ve en yakın ağ düğümüne bağlar. */
    fun onMapLongPress(point: LatLng) {
        val nearest = DemoNetworkData.nearestNode(point)
        val place = Place(
            id = "map_${nearest.id}",
            name = "Harita Seçimi: ${nearest.name}",
            subtitle = "Haritada uzun basılan noktaya en yakın ağ noktası",
            position = point,
            nodeId = nearest.id
        )
        selectDestination(place)
    }

    fun swapOriginAndDestination() {
        val state = _uiState.value
        val dest = state.destination ?: return
        _uiState.update {
            it.copy(
                origin = dest,
                destination = state.origin,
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

        val request = RouteRequest(
            origin = state.origin.position,
            destination = destination.position,
            originName = state.origin.name,
            destinationName = destination.name,
            profile = profile,
            originNodeId = if (useDemoNodes) state.origin.nodeId else null,
            destinationNodeId = if (useDemoNodes) destination.nodeId else null
        )

        calculationGeneration++
        val generation = calculationGeneration
        _uiState.update { it.copy(isCalculatingRoutes = true, statusMessage = null) }

        viewModelScope.launch {
            val result = runCatching {
                routingCoordinator.calculateRoutes(request, state.routingMode)
            }.getOrElse { error ->
                RouteResult(
                    options = emptyList(),
                    recommendedId = null,
                    notice = "Rota hesaplanamadı: ${error.message ?: "bilinmeyen hata"}",
                    source = if (state.routingMode == RoutingMode.DEMO) RouteSource.DEMO else RouteSource.VALHALLA
                )
            }
            if (generation != calculationGeneration) return@launch
            _uiState.update { current ->
                current.copy(
                    isCalculatingRoutes = false,
                    routeResult = result,
                    selectedRouteId = result.recommendedId ?: result.options.firstOrNull()?.id,
                    statusMessage = result.notice
                        ?: if (result.options.isEmpty()) "Bu araç profili için güvenli rota bulunamadı." else null
                )
            }
        }
    }

    /** Seçili rotayı navigasyon oturumuna koyar. Rota yoksa false döner. */
    fun prepareNavigation(simulate: Boolean): Boolean {
        val state = _uiState.value
        val route = state.selectedRoute ?: return false
        val destination = state.destination ?: return false
        ServiceLocator.navigationSession.start(
            route = route,
            profile = state.profile,
            destinationName = destination.name,
            simulate = simulate
        )
        return true
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
