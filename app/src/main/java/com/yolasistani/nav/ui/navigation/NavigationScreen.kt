package com.yolasistani.nav.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.formatClock
import com.yolasistani.nav.domain.model.formatDistanceMeters
import com.yolasistani.nav.domain.model.formatDurationMinutes
import com.yolasistani.nav.domain.model.formatManeuverDistance
import com.yolasistani.nav.service.NavigationForegroundService
import com.yolasistani.nav.ui.components.MapController
import com.yolasistani.nav.ui.components.MapRenderState
import com.yolasistani.nav.ui.components.MapRouteLine
import com.yolasistani.nav.ui.components.OsmMapView
import com.yolasistani.nav.ui.components.VehicleMarkerState
import com.yolasistani.nav.ui.theme.NavCardDay
import com.yolasistani.nav.ui.theme.NavCardNight
import com.yolasistani.nav.ui.theme.NavOnCard
import com.yolasistani.nav.ui.theme.NavOnCardMuted
import com.yolasistani.nav.ui.theme.NavWarningBg
import com.yolasistani.nav.ui.theme.NavWarningText
import com.yolasistani.nav.ui.theme.RouteSafeBlue
import com.yolasistani.nav.ui.theme.RouteUnsafeRed

@Composable
fun NavigationScreen(
    viewModel: NavigationViewModel,
    darkTheme: Boolean,
    onExit: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val mapController = remember { MapController() }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val locationGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        viewModel.onLocationPermissionResult(locationGranted)
    }

    LaunchedEffect(Unit) {
        viewModel.onScreenStarted()
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    // Aktif navigasyon sırasında ön plan servisi ile süreci canlı tut
    DisposableEffect(Unit) {
        NavigationForegroundService.start(
            context = context,
            title = "Yol Asistanı navigasyonu aktif",
            text = "${state.destinationName.ifBlank { "Hedef" }} hedefine gidiliyor"
        )
        onDispose {
            NavigationForegroundService.stop(context)
        }
    }

    val exitNavigation: () -> Unit = {
        viewModel.exitNavigation()
        onExit()
    }

    BackHandler {
        exitNavigation()
    }

    val renderState = MapRenderState(
        routes = if (state.hasRoute) {
            listOf(
                MapRouteLine(
                    id = "active_route",
                    points = state.polyline,
                    color = if (state.routeSafe) RouteSafeBlue.toArgb() else RouteUnsafeRed.toArgb(),
                    widthDp = 14f
                )
            )
        } else {
            emptyList()
        },
        vehicle = if (state.hasRoute) VehicleMarkerState(state.position, state.heading) else null,
        followVehicle = state.hasRoute && state.followVehicle,
        nightMode = darkTheme
    )

    Box(modifier = Modifier.fillMaxSize()) {
        OsmMapView(
            renderState = renderState,
            modifier = Modifier.fillMaxSize(),
            mapController = mapController
        )

        if (!state.hasRoute) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Aktif rota bulunamadı", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Ana ekrandan bir rota seçip navigasyonu başlatın.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = exitNavigation) { Text("Geri Dön") }
                }
            }
            return@Box
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // ---------- ÜST: yüksek kontrastlı dönüş yönlendirmesi ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = if (darkTheme) NavCardNight else NavCardDay,
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            ManeuverIcon(
                                maneuver = state.nextManeuver,
                                modifier = Modifier.size(44.dp),
                                tint = NavOnCard
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val distanceText = if (state.nextManeuver == ManeuverType.ARRIVE) {
                                "Hedef"
                            } else {
                                formatManeuverDistance(state.distanceToNextManeuver)
                            }
                            Text(
                                text = distanceText,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavOnCard
                            )
                            Text(
                                text = state.nextInstruction,
                                style = MaterialTheme.typography.titleMedium,
                                color = NavOnCard,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.nextRoadName.isNotBlank()) {
                                Text(
                                    text = state.nextRoadName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NavOnCardMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = exitNavigation) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Navigasyonu bitir",
                                tint = NavOnCard
                            )
                        }
                    }
                }

                // Tehlike / kısıtlama uyarı bandı
                val warning = state.warningMessage
                if (!warning.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = NavWarningBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = null,
                                tint = NavWarningText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = warning,
                                style = MaterialTheme.typography.bodyMedium,
                                color = NavWarningText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Engelden kaçınma bilgisi
                val notice = state.navigationNotice
                if (!notice.isNullOrBlank() && !state.isFinished) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = notice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // ---------- ALT: kalan süre, ETA, hız, hız limiti ve kontroller ----------
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 8.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        NavMetric(
                            label = "Kalan süre",
                            value = formatDurationMinutes(state.remainingDurationSeconds)
                        )
                        NavMetric(
                            label = "Kalan mesafe",
                            value = formatDistanceMeters(state.remainingDistanceMeters)
                        )
                        NavMetric(
                            label = "Varış",
                            value = formatClock(state.etaEpochMillis)
                        )
                        NavMetric(
                            label = "Hız",
                            value = "${state.speedKmh}",
                            unit = "km/sa"
                        )
                        SpeedLimitBadge(
                            limitKmh = state.speedLimitKmh,
                            currentSpeedKmh = state.speedKmh
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = state.currentRoadName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.profileBadge.isNotBlank()) {
                            Text(
                                text = state.profileBadge,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (state.isFinished) {
                        Button(
                            onClick = exitNavigation,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Hedefe ulaştınız – Navigasyonu Bitir")
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { viewModel.toggleSimulation() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (state.isSimulating) Icons.Filled.Close else Icons.Filled.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (state.isSimulating) "Duraklat" else "Rotayı Simüle Et",
                                    maxLines = 1
                                )
                            }
                            FilledTonalButton(onClick = { viewModel.toggleVoice() }) {
                                Text(
                                    text = if (state.voiceEnabled) "Ses Açık" else "Ses Kapalı",
                                    maxLines = 1
                                )
                            }
                            Button(onClick = exitNavigation) {
                                Text("Bitir", maxLines = 1)
                            }
                        }
                        if (state.isUsingGps) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "GPS konumu ile ilerleniyor",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavMetric(label: String, value: String, unit: String? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            if (unit != null) {
                Spacer(Modifier.width(2.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** Yuvarlak trafik levhası görünümünde hız limiti göstergesi. */
@Composable
private fun SpeedLimitBadge(limitKmh: Int, currentSpeedKmh: Int) {
    val over = currentSpeedKmh > limitKmh + 5
    val ringColor = if (over) Color(0xFFD93025) else Color(0xFFD93025)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(width = 4.dp, color = ringColor, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = limitKmh.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1B1F24)
            )
            Text(
                text = "LIMIT",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF5F6368)
            )
        }
    }
}

/** Manevra tipine göre dönüş oku çizen bileşen. */
@Composable
fun ManeuverIcon(
    maneuver: ManeuverType,
    modifier: Modifier = Modifier,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 24f
        val ox = (w - 24f * s) / 2f
        val oy = (h - 24f * s) / 2f

        when (maneuver) {
            ManeuverType.ARRIVE -> {
                val center = Offset(w / 2f, h / 2f)
                drawCircle(color = tint.copy(alpha = 0.22f), radius = 9.5f * s, center = center)
                drawCircle(
                    color = tint,
                    radius = 9.5f * s,
                    center = center,
                    style = Stroke(width = 2.2f * s)
                )
                drawCircle(color = tint, radius = 3.6f * s, center = center)
            }

            ManeuverType.ROUNDABOUT -> {
                val ringSize = Size(16f * s, 16f * s)
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 285f,
                    useCenter = false,
                    topLeft = Offset(w / 2f - 8f * s, h / 2f - 8f * s),
                    size = ringSize,
                    style = Stroke(width = 2.6f * s, cap = StrokeCap.Round)
                )
                val head = Path().apply {
                    moveTo(20.5f * s + ox, 3.2f * s + oy)
                    lineTo(21.0f * s + ox, 10.4f * s + oy)
                    lineTo(14.4f * s + ox, 8.2f * s + oy)
                    close()
                }
                drawPath(head, color = tint)
            }

            else -> {
                val angle = when (maneuver) {
                    ManeuverType.STRAIGHT, ManeuverType.DEPART, ManeuverType.MERGE -> 0f
                    ManeuverType.SLIGHT_RIGHT -> 35f
                    ManeuverType.TURN_RIGHT -> 90f
                    ManeuverType.SHARP_RIGHT -> 140f
                    ManeuverType.SLIGHT_LEFT -> -35f
                    ManeuverType.TURN_LEFT -> -90f
                    ManeuverType.SHARP_LEFT -> -140f
                    ManeuverType.UTURN -> 180f
                    else -> 0f
                }
                val arrow = Path().apply {
                    moveTo(12f * s + ox, 2.5f * s + oy)
                    lineTo(19.5f * s + ox, 12.8f * s + oy)
                    lineTo(14.2f * s + ox, 12.8f * s + oy)
                    lineTo(14.2f * s + ox, 21.5f * s + oy)
                    lineTo(9.8f * s + ox, 21.5f * s + oy)
                    lineTo(9.8f * s + ox, 12.8f * s + oy)
                    lineTo(4.5f * s + ox, 12.8f * s + oy)
                    close()
                }
                rotate(degrees = angle, pivot = Offset(w / 2f, h / 2f)) {
                    drawPath(arrow, color = tint)
                }
            }
        }
    }
}
