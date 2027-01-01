package com.yolasistani.nav.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RoutingMode
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.model.formatClock
import com.yolasistani.nav.domain.model.formatDistanceMeters
import com.yolasistani.nav.domain.model.formatDurationMinutes
import com.yolasistani.nav.domain.model.summarizeAvoidedHazards
import com.yolasistani.nav.ui.components.MapController
import com.yolasistani.nav.ui.components.MapRenderState
import com.yolasistani.nav.ui.components.MapRouteLine
import com.yolasistani.nav.ui.components.OsmMapView
import com.yolasistani.nav.ui.theme.RouteAltGray
import com.yolasistani.nav.ui.theme.RouteSafeBlue
import com.yolasistani.nav.ui.theme.RouteUnsafeRed
import com.yolasistani.nav.ui.theme.TrafficGreen
import com.yolasistani.nav.ui.theme.TrafficOrange
import com.yolasistani.nav.ui.theme.TrafficRed
import com.yolasistani.nav.ui.theme.TrafficYellow
import com.yolasistani.nav.ui.theme.trafficColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    darkTheme: Boolean,
    mapStyle: MapStyle,
    onStartNavigation: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mapController = remember { MapController() }
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    /** Kullanıcı haritayı kendi eliyle sürükleyip yakınlaştırdıysa "Konumuma dön" düğmesi öne çıkar. */
    var userPanned by remember { mutableStateOf(false) }
    var showMapStyleSheet by remember { mutableStateOf(false) }

    // Gerçek GPS konumu için izin iste: başlangıç noktası telefonun bulunduğu yer olur.
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        viewModel.onLocationPermission(granted = fine || coarse, precise = fine)
    }
    val requestLocationPermission: () -> Unit = {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }
    LaunchedEffect(Unit) {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) {
            viewModel.onLocationPermission(granted = true, precise = fine)
        } else {
            requestLocationPermission()
        }
    }
    val openLocationSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        Unit
    }

    val renderState = buildMapRenderState(state, mapStyle)

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Long)
        viewModel.consumeStatusMessage()
    }

    // Yeni rota sığdırıldığında "Konumuma dön" uyarısı kalkar
    LaunchedEffect(state.destination?.id, state.routeVersion) {
        userPanned = false
    }

    BackHandler(enabled = state.showSearchResults) {
        viewModel.closeSearchResults()
        focusManager.clearFocus()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        OsmMapView(
            renderState = renderState,
            modifier = Modifier.fillMaxSize(),
            mapController = mapController,
            onLongPress = { point -> viewModel.onMapLongPress(point) },
            onMapMoved = { userPanned = true }
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // ---------- ÜST BÖLGE: arama çubuğu, araç çipleri, rozetler ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp
                ) {
                    TextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::onSearchQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) viewModel.onSearchFocused()
                            },
                        placeholder = {
                            Text(
                                text = "Adres, sokak, plaza veya işletme ara (örn. Kıble Sokak, Ataşehir Fortis)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Ara") },
                        trailingIcon = {
                            when {
                                state.isSearching -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )

                                state.searchQuery.isNotEmpty() -> IconButton(
                                    onClick = { viewModel.clearSearchQuery() }
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Aramayı temizle")
                                }

                                state.showSearchResults -> IconButton(
                                    onClick = {
                                        viewModel.closeSearchResults()
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                    }
                                ) {
                                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Sonuçları kapat")
                                }
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        })
                    )
                }

                // Arama önerileri: kutu boşken "son aramalar" (en fazla 5), yazarken gerçek adres sonuçları
                val searchDropdownVisible = state.showSearchResults && (
                    state.searchQuery.isNotBlank() || state.recentPlaces.isNotEmpty()
                    )
                if (searchDropdownVisible) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Text(
                                text = if (state.searchQuery.isBlank()) "Son aramalar" else "Adres ve yer sonuçları",
                                modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.searchResults.isEmpty()) {
                                Text(
                                    text = if (state.isSearching) {
                                        "Aranıyor…"
                                    } else {
                                        "Sonuç bulunamadı. Sokak, mahalle ya da işletme/plaza adını farklı yazmayı deneyin " +
                                            "(örn. \"Kıble Sokak Ataşehir\"); adres araması için internet bağlantısı gerekir."
                                    },
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 14.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                LazyColumn(modifier = Modifier.heightIn(max = 290.dp)) {
                                    items(state.searchResults, key = { it.id }) { place: Place ->
                                        ListItem(
                                            headlineContent = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        place.name,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    val badge = place.category?.takeIf { it.isPoi }?.label
                                                    if (badge != null) {
                                                        Spacer(Modifier.width(8.dp))
                                                        Surface(
                                                            shape = RoundedCornerShape(50),
                                                            color = MaterialTheme.colorScheme.secondaryContainer
                                                        ) {
                                                            Text(
                                                                badge,
                                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                }
                                            },
                                            supportingContent = {
                                                Text(
                                                    place.subtitle,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            leadingContent = {
                                                Icon(
                                                    Icons.Filled.Place,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                            modifier = Modifier.clickable {
                                                viewModel.selectDestination(place)
                                                focusManager.clearFocus()
                                                keyboard?.hide()
                                            }
                                        )
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Tek dokunuşla araç tipi değiştirme çipleri
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VehicleType.values().forEach { type ->
                        val selected = state.selectedVehicle == type
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectVehicle(type) },
                            label = { Text(type.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Araç rozeti, mod ve tema düğmeleri
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        InfoPill(
                            text = state.profile.badge,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        // GPS durum rozeti: sabitlenince dokununca harita konumunuza gider
                        val gpsFix = state.userLocation != null
                        InfoPill(
                            text = when {
                                gpsFix -> "GPS ±${state.userAccuracyMeters?.roundToInt() ?: 0} m"
                                state.locationError != null -> "Konum kapalı"
                                !state.locationPermissionGranted || !state.preciseLocationGranted -> "Hassas konum izni"
                                else -> "GPS aranıyor…"
                            },
                            container = if (gpsFix) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            content = if (gpsFix) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = {
                                when {
                                    gpsFix -> viewModel.focusOnUser()
                                    !state.locationPermissionGranted || !state.preciseLocationGranted -> requestLocationPermission()
                                    state.locationError != null -> openLocationSettings()
                                    else -> viewModel.focusOnUser()
                                }
                            }
                        )
                        InfoPill(
                            text = if (state.routingMode == RoutingMode.DEMO) "Demo Modu" else "Canlı Mod",
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = { viewModel.toggleRoutingMode() }
                        )
                        InfoPill(
                            text = "Tema: ${state.themeMode.label}",
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = { viewModel.cycleThemeMode() }
                        )
                        InfoPill(
                            text = "Harita: ${state.mapStyle.label}",
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = { showMapStyleSheet = true }
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledTonalIconButton(onClick = { viewModel.setProfileSheetVisible(true) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Araç profilini düzenle")
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // ---------- ALT BÖLGE: hedef / rota önizleme paneli ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 8.dp)
            ) {
                // Konumuma git / Konumuma dön düğmesi: harita elle kaydırıldıysa geniş "Konumuma dön" düğmesi olur
                val recenterAction: () -> Unit = {
                    userPanned = false
                    when {
                        state.userLocation != null -> viewModel.focusOnUser()
                        !state.locationPermissionGranted || !state.preciseLocationGranted -> requestLocationPermission()
                        state.locationError != null -> openLocationSettings()
                        else -> viewModel.focusOnUser()
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp, end = 2.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    if (userPanned) {
                        FilledTonalButton(onClick = recenterAction) {
                            Icon(Icons.Filled.LocationOn, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Konumuma dön")
                        }
                    } else {
                        FilledTonalIconButton(onClick = recenterAction) {
                            Icon(Icons.Filled.LocationOn, contentDescription = "Konumuma git")
                        }
                    }
                }

                val destination = state.destination
                val result = state.routeResult
                when {
                    destination == null -> EmptyDestinationPanel(
                        onDemoRoute = { viewModel.resetToDemoRoute() }
                    )

                    state.isCalculatingRoutes || result == null -> CalculatingPanel(
                        originName = state.origin.name,
                        destinationName = destination.name
                    )

                    result.options.isEmpty() -> NoRoutePanel(
                        message = result.notice ?: "Bu araç profili için güvenli rota bulunamadı.",
                        onRetry = { viewModel.calculateRoutes() }
                    )

                    else -> RoutePreviewPanel(
                        state = state,
                        viewModel = viewModel,
                        onStartNavigation = onStartNavigation
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 290.dp)
        )
    }

    if (state.showProfileSheet) {
        ProfileSheet(
            profile = state.profile,
            onDismiss = { viewModel.setProfileSheetVisible(false) },
            onSave = { updated ->
                viewModel.updateProfile(updated)
                viewModel.setProfileSheetVisible(false)
            },
            onReset = {
                viewModel.resetProfileToDefaults(state.selectedVehicle)
                viewModel.setProfileSheetVisible(false)
            }
        )
    }

    if (showMapStyleSheet) {
        MapStyleSheet(
            selected = state.mapStyle,
            onSelect = { style ->
                viewModel.setMapStyle(style)
                showMapStyleSheet = false
            },
            onDismiss = { showMapStyleSheet = false }
        )
    }
}

/** Harita görünümü seçim sayfası: Otomatik, Standart, Gece, Açık, Uydu, Arazi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapStyleSheet(
    selected: MapStyle,
    onSelect: (MapStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Text(
                text = "Harita Görünümü",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Gece seçeneği artık siyah filtre değil; sokak isimleri koyu zeminde de okunaklıdır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Spacer(Modifier.height(6.dp))
            MapStyle.values().forEach { style ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelect(style) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = style == selected, onClick = { onSelect(style) })
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = style.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = style.description,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Harita verisi © OpenStreetMap katkıcıları • koyu/açık/uydu: © Esri, HERE, Garmin • topo: © OpenTopoMap (CC-BY-SA)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

/** Harita üzerinde gösterilecek rotaları, tehlikeleri ve işaretleri hesaplar. */
private fun buildMapRenderState(state: HomeUiState, mapStyle: MapStyle): MapRenderState {
    val result = state.routeResult
    val selected = state.selectedRoute
    val lines = mutableListOf<MapRouteLine>()

    if (result != null && selected != null) {
        // Seçili olmayan alternatifler önce (altta) çizilir
        result.options.filter { it.id != selected.id }.forEach { option ->
            val color = if (option.isSafeForVehicle) {
                RouteAltGray
            } else {
                RouteUnsafeRed.copy(alpha = 0.6f)
            }
            lines.add(
                MapRouteLine(
                    id = option.id,
                    points = option.polyline,
                    color = color.toArgb(),
                    widthDp = 5f,
                    dashed = true
                )
            )
        }
        // Seçili rota en üstte
        lines.add(
            MapRouteLine(
                id = selected.id,
                points = selected.polyline,
                color = if (selected.isSafeForVehicle) RouteSafeBlue.toArgb() else RouteUnsafeRed.toArgb(),
                widthDp = 6f
            )
        )
        // Gerçek trafik verisi varsa (TomTom): rota akıcı=yeşil, hafif=sarı, yoğun=turuncu, ağır=kırmızı
        // parçalarla boyanır; veri olmayan kısımlar mavi kalır.
        if (selected.isSafeForVehicle) {
            selected.trafficSpans.forEachIndexed { index, span ->
                lines.add(
                    MapRouteLine(
                        id = "${selected.id}_traffic_$index",
                        points = span.points,
                        color = trafficColor(span.level).toArgb(),
                        widthDp = 6f
                    )
                )
            }
        }
    }

    val destination = state.destination
    // Rota hazır değilken (hesaplanıyor / sonuç yok) bile başlangıç ve hedef birlikte çerçevelenir;
    // böylece hedef seçilir seçilmez bitiş çizgisi (damalı bayrak) haritada görünür.
    val fitPoints = when {
        selected != null -> selected.polyline
        result?.options?.firstOrNull() != null -> result.options.first().polyline
        destination != null -> listOf(state.origin.position, destination.position)
        else -> emptyList()
    }
    val fitKey = if (destination == null) {
        null
    } else {
        // GPS noktası saniyede bir milimetre düzeyinde değiştiği için koordinatlar anahtara DAHİL EDİLMEZ:
        // aksi halde her GPS güncellemesi haritayı yeniden sığdırır, kullanıcı parmakla yakınlaştırdığında
        // harita kendiliğinden küçülürdü. Sığdırma yalnızca yeni hedef / yeni rota / araç değişiminde yapılır.
        String.format(
            Locale.US, "%s|%s|%s|%d|%s|%s",
            destination.id,
            result?.options?.joinToString(",") { it.id }.orEmpty(),
            state.selectedRouteId.orEmpty(),
            state.routeVersion,
            state.selectedVehicle.name,
            state.routingMode.name
        )
    }

    return MapRenderState(
        routes = lines,
        hazards = state.hazards,
        // Başlangıç gerçek GPS konumuysa mavi nokta zaten gösterilir; ayrıca başlangıç pinine gerek yok.
        startPoint = if (state.originIsUserLocation) null else state.origin.position,
        destinationPoint = destination?.position,
        destinationLabel = destination?.name,
        userLocation = state.userLocation,
        recenterKey = state.userLocationFocusKey,
        recenterZoom = 16.0,
        fitKey = fitKey,
        fitPoints = fitPoints,
        mapStyle = mapStyle
    )
}

@Composable
private fun InfoPill(
    text: String,
    container: Color,
    content: Color,
    onClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        modifier = Modifier.then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
        )
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1
        )
    }
}

@Composable
private fun EmptyDestinationPanel(onDemoRoute: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Nereye gidiyoruz?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Arama çubuğundan bir hedef seçin veya haritada bir noktaya uzun basın. " +
                    "Seçili aracınızın ölçülerine uymayan alçak geçit, ağırlık sınırı ve dar sokaklardan otomatik kaçınılır.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = onDemoRoute, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Demo Rotası: Taksim → Büyük İstanbul Otogarı")
            }
        }
    }
}

@Composable
private fun CalculatingPanel(originName: String, destinationName: String) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Aracınız için en güvenli rota hesaplanıyor…",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "$originName → $destinationName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun NoRoutePanel(message: String, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(8.dp))
                Text("Rota oluşturulamadı", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Tekrar Dene")
            }
        }
    }
}

@Composable
private fun RoutePreviewPanel(
    state: HomeUiState,
    viewModel: HomeViewModel,
    onStartNavigation: () -> Unit
) {
    val route = state.selectedRoute ?: return
    val result = state.routeResult ?: return
    val destinationName = state.destination?.name.orEmpty()
    val destinationId = state.destination?.id

    // Bilgi kartı küçültülebilir: başlık/tutamaç aşağı çekilince veya dokunulunca kart kapanır (harita genişler),
    // yukarı çekilince / tekrar dokunulunca detaylar ve alternatif rotalar açılır.
    var expanded by rememberSaveable(destinationId) { mutableStateOf(true) }
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val dragThreshold = with(LocalDensity.current) { 36.dp.toPx() }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 12.dp,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            // Tutamak + başlık: dokununca aç/kapa, aşağı/yukarı sürükleyince aç/kapa
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onDragEnd = {
                                if (dragAccum > dragThreshold) expanded = false
                                else if (dragAccum < -dragThreshold) expanded = true
                                dragAccum = 0f
                            },
                            onDragCancel = { dragAccum = 0f }
                        ) { _, dragAmount -> dragAccum += dragAmount }
                    }
                    .clickable { expanded = !expanded }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp, bottom = 6.dp)
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    )
                }
                Row(verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (route.isRecommended) "Aracınız İçin En Güvenli Rota" else route.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (expanded) {
                            Text(
                                text = "${state.origin.name} → $destinationName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = "${formatDurationMinutes(route.durationSeconds)} • ${formatDistanceMeters(route.distanceMeters)} • Varış " +
                                    formatClock(System.currentTimeMillis() + (route.durationSeconds * 1000).toLong()),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (route.isSafeForVehicle) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        }
                    ) {
                        Text(
                            text = if (route.isSafeForVehicle) "Güvenli" else "Kısıtlı",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (route.isSafeForVehicle) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                        contentDescription = if (expanded) "Kartı küçült" else "Kartı büyüt",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(8.dp))

                    // Süre / mesafe / ETA
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        MetricBlock(value = formatDurationMinutes(route.durationSeconds), label = "Süre")
                        MetricBlock(value = formatDistanceMeters(route.distanceMeters), label = "Mesafe")
                        MetricBlock(
                            value = formatClock(System.currentTimeMillis() + (route.durationSeconds * 1000).toLong()),
                            label = "Tahmini varış"
                        )
                    }

                    // Kısıtlama nedeniyle alternatif rota bilgisi
                    val notice = result.notice
                    if (!notice.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(
                            text = notice,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                            icon = Icons.Filled.Info
                        )
                    }

                    // Kaçınılan engeller kartı
                    if (route.avoidedHazards.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        InfoBanner(
                            title = "Kaçınılan engeller",
                            text = summarizeAvoidedHazards(route.avoidedHazards),
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                            icon = Icons.Filled.CheckCircle
                        )
                    }

                    // Seçili rota araca uymuyorsa ihlalleri göster
                    if (route.violations.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        InfoBanner(
                            title = "Aracınıza uygun olmayan kısıtlamalar",
                            text = route.violations.joinToString("\n") { "• ${it.title}: ${it.reason}" },
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                            icon = Icons.Filled.Warning,
                            iconTint = MaterialTheme.colorScheme.error
                        )
                    }

                    // Trafik akış renkleri: yalnızca gerçek trafik verisi (TomTom) geldiyse gösterilir
                    if (route.trafficSpans.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TrafficLegendItem(TrafficGreen, "Akıcı")
                            TrafficLegendItem(TrafficYellow, "Hafif")
                            TrafficLegendItem(TrafficOrange, "Yoğun")
                            TrafficLegendItem(TrafficRed, "Ağır")
                            Text(
                                text = "Trafik: TomTom",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (state.isLoadingTraffic) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Trafik bilgisi alınıyor…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (state.trafficUnavailable) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Trafik bilgisi alınamadı — rota tek renk gösteriliyor.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Alternatif rotaları karşılaştırma kartları
                    if (result.options.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Rota seçeneklerini karşılaştır",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        val recommended = result.options.firstOrNull { it.isRecommended } ?: result.options.firstOrNull()
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(result.options, key = { it.id }) { option ->
                                RouteOptionCard(
                                    option = option,
                                    recommended = recommended,
                                    selected = option.id == route.id,
                                    onClick = { viewModel.selectRoute(option.id) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Aksiyon: yalnızca Başla (simülasyon düğmesi kaldırıldı) — kart küçültülse de görünür kalır
            Button(
                onClick = {
                    if (viewModel.prepareNavigation()) onStartNavigation()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Başla", maxLines = 1)
            }

            if (!route.isSafeForVehicle) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Bu rota seçili aracınızın ölçülerine uymayan kısıtlamalar içeriyor. Güvenli rota için ilk karta dönün.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun MetricBlock(value: String, label: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InfoBanner(
    text: String,
    container: Color,
    content: Color,
    icon: ImageVector,
    title: String? = null,
    iconTint: Color = content
) {
    Surface(shape = RoundedCornerShape(14.dp), color = container, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column {
                if (title != null) {
                    Text(text = title, style = MaterialTheme.typography.labelLarge, color = content)
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = content,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RouteOptionCard(
    option: RouteOption,
    recommended: RouteOption?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
        },
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .width(200.dp)
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = when {
                    option.isRecommended -> "En Güvenli"
                    option.id == "fastest_unsafe" -> "En Hızlı (kısıtlı)"
                    else -> option.title
                },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${formatDurationMinutes(option.durationSeconds)} • ${formatDistanceMeters(option.distanceMeters)}",
                style = MaterialTheme.typography.titleMedium
            )
            // Alternatifin önerilen rotaya göre farkı ("Benzer süre" mi, kaç dk/km fark) açıkça yazılır
            val base = recommended
            if (base != null && base.id != option.id) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = describeRouteDelta(option, base),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            val statusText = when {
                !option.isSafeForVehicle -> "${option.violations.size} kısıtlama ihlali"
                option.avoidedHazards.isNotEmpty() -> "Aracınıza uygun • ${option.avoidedHazards.size} engelden kaçınıldı"
                else -> "Aracınıza uygun"
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = if (option.isSafeForVehicle) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.error
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Alternatif rotanın önerilen rotaya göre süre/mesafe farkını okunur Türkçe metne çevirir. */
private fun describeRouteDelta(option: RouteOption, recommended: RouteOption): String {
    val diffMinutes = Math.round((option.durationSeconds - recommended.durationSeconds) / 60.0).toInt()
    val diffKm = (option.distanceMeters - recommended.distanceMeters) / 1000.0
    if (diffMinutes == 0 && abs(diffKm) < 0.4) return "Benzer süre ve mesafe"
    val parts = mutableListOf<String>()
    parts.add(
        when {
            diffMinutes < 0 -> "${-diffMinutes} dk daha hızlı"
            diffMinutes > 0 -> "$diffMinutes dk daha uzun"
            else -> "Aynı süre"
        }
    )
    if (abs(diffKm) >= 0.1) {
        parts.add(
            if (diffKm < 0) {
                String.format(Locale.US, "%.1f km daha kısa", -diffKm)
            } else {
                String.format(Locale.US, "%.1f km daha uzun", diffKm)
            }
        )
    }
    return "Önerilene göre: " + parts.joinToString(", ")
}

@Composable
private fun TrafficLegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(width = 14.dp, height = 5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
