package com.yolasistani.nav.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.yolasistani.nav.R
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** Haritada çizilecek rota çizgisi. */
data class MapRouteLine(
    val id: String,
    val points: List<LatLng>,
    val color: Int,
    val widthDp: Float,
    val dashed: Boolean = false
)

/** Harita üzerindeki araç işareti. */
data class VehicleMarkerState(
    val position: LatLng,
    val heading: Float
)

/** Compose tarafından haritaya uygulanan tüm görsel durum. */
data class MapRenderState(
    val routes: List<MapRouteLine> = emptyList(),
    val hazards: List<MapHazard> = emptyList(),
    val startPoint: LatLng? = null,
    val destinationPoint: LatLng? = null,
    /** Hedef işaretine dokununca açılan bilgi balonunun başlığı (genelde seçilen yerin adı). */
    val destinationLabel: String? = null,
    /** Telefondan gelen gerçek GPS konumu (mavi nokta). */
    val userLocation: LatLng? = null,
    /** Değiştiğinde harita kamerası [userLocation] noktasına kaydırılır (rota sığdırma yoksa). */
    val userFocusKey: Int = 0,
    val vehicle: VehicleMarkerState? = null,
    val fitKey: String? = null,
    val fitPoints: List<LatLng> = emptyList(),
    val followVehicle: Boolean = false,
    val nightMode: Boolean = false
)

/**
 * osmdroid MapView'ini saran ve overlays'i (rota, tehlike, başlangıç/hedef, araç)
 * verilen [MapRenderState]'e göre güncelleyen denetleyici.
 */
class MapController {

    private var mapView: MapView? = null
    private var lastState: MapRenderState? = null
    private var longPressHandler: ((LatLng) -> Unit)? = null
    private var eventsOverlay: MapEventsOverlay? = null

    private val routeOverlays = mutableListOf<Polyline>()
    private val hazardOverlays = mutableListOf<Marker>()
    private var startMarker: Marker? = null
    private var destinationMarker: Marker? = null
    private var userMarker: Marker? = null
    private var vehicleMarker: Marker? = null
    private var lastCameraTarget: LatLng? = null
    private var lastFollow: Boolean = false

    private val nightFilter = ColorMatrixColorFilter(
        ColorMatrix().apply {
            setSaturation(0.15f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    )

    fun setLongPressHandler(handler: ((LatLng) -> Unit)?) {
        longPressHandler = handler
    }

    /** Haritanın yaşam döngüsünü Compose yaşam döngüsüne bağlar. */
    fun resume() {
        mapView?.onResume()
    }

    fun pause() {
        mapView?.onPause()
    }

    private fun attach(map: MapView) {
        mapView = map
        val receiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean = false
            override fun longPressHelper(p: GeoPoint): Boolean {
                longPressHandler?.invoke(LatLng(p.latitude, p.longitude))
                return true
            }
        }
        val overlay = MapEventsOverlay(receiver)
        eventsOverlay = overlay
        map.overlays.add(0, overlay)
    }

    fun render(map: MapView, state: MapRenderState) {
        if (mapView !== map) attach(map)
        val previous = lastState
        if (state == previous) return
        lastState = state

        // Gece sürüş modu: harita karolarına koyu renk filtresi uygula
        if (state.nightMode != previous?.nightMode) {
            map.overlayManager.tilesOverlay.setColorFilter(if (state.nightMode) nightFilter else null)
        }

        // Rotalar
        if (state.routes != previous?.routes) {
            routeOverlays.forEach { map.overlays.remove(it) }
            routeOverlays.clear()
            val density = map.resources.displayMetrics.density
            state.routes.forEach { line ->
                val polyline = Polyline(map).apply {
                    setPoints(line.points.map { GeoPoint(it.lat, it.lng) })
                    outlinePaint.color = line.color
                    outlinePaint.strokeWidth = line.widthDp * density
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                    outlinePaint.pathEffect = if (line.dashed) DashPathEffect(floatArrayOf(22f, 14f), 0f) else null
                    isGeodesic = true
                    setInfoWindow(null)
                }
                routeOverlays.add(polyline)
                map.overlays.add(polyline)
            }
        }

        // Tehlike / kısıtlama noktaları
        if (state.hazards != previous?.hazards) {
            hazardOverlays.forEach { map.overlays.remove(it) }
            hazardOverlays.clear()
            state.hazards.forEach { hazard ->
                val iconRes = if (hazard.isDanger) R.drawable.ic_hazard_low else R.drawable.ic_hazard_warn
                val marker = Marker(map).apply {
                    position = GeoPoint(hazard.position.lat, hazard.position.lng)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = ContextCompat.getDrawable(map.context, iconRes)?.mutate()
                    setInfoWindowAnchor(Marker.ANCHOR_CENTER, 0.25f)
                    title = hazard.name
                    snippet = hazard.description
                    relatedObject = hazard
                    setOnMarkerClickListener { m, _ ->
                        m.showInfoWindow()
                        true
                    }
                }
                hazardOverlays.add(marker)
                map.overlays.add(marker)
            }
        }

        // Başlangıç işareti
        if (state.startPoint != previous?.startPoint) {
            startMarker?.let { map.overlays.remove(it) }
            startMarker = state.startPoint?.let { point ->
                Marker(map).apply {
                    position = GeoPoint(point.lat, point.lng)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = ContextCompat.getDrawable(map.context, R.drawable.ic_pin_start)?.mutate()
                    setInfoWindowAnchor(Marker.ANCHOR_CENTER, 0.2f)
                    title = "Başlangıç"
                    setOnMarkerClickListener { m, _ ->
                        m.showInfoWindow()
                        true
                    }
                }.also { map.overlays.add(it) }
            }
        }

        // Hedef işareti: damalı "bitiş çizgisi" bayrağı (direğin ucu hedef koordinatına oturur)
        if (state.destinationPoint != previous?.destinationPoint || state.destinationLabel != previous?.destinationLabel) {
            destinationMarker?.let { map.overlays.remove(it) }
            destinationMarker = state.destinationPoint?.let { point ->
                Marker(map).apply {
                    position = GeoPoint(point.lat, point.lng)
                    setAnchor(0.475f, 1.0f)
                    icon = ContextCompat.getDrawable(map.context, R.drawable.ic_finish_flag)?.mutate()
                    setInfoWindowAnchor(Marker.ANCHOR_CENTER, 0.05f)
                    title = state.destinationLabel?.takeIf { it.isNotBlank() } ?: "Hedef (bitiş çizgisi)"
                    setOnMarkerClickListener { m, _ ->
                        m.showInfoWindow()
                        true
                    }
                }.also { map.overlays.add(it) }
            }
        }

        // Kullanıcının gerçek GPS konumu (mavi nokta)
        if (state.userLocation != previous?.userLocation) {
            userMarker?.let { map.overlays.remove(it) }
            userMarker = state.userLocation?.let { point ->
                Marker(map).apply {
                    position = GeoPoint(point.lat, point.lng)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = ContextCompat.getDrawable(map.context, R.drawable.ic_pin_start)?.mutate()
                    setInfoWindowAnchor(Marker.ANCHOR_CENTER, 0.2f)
                    title = "Mevcut Konumunuz"
                    setOnMarkerClickListener { m, _ ->
                        m.showInfoWindow()
                        true
                    }
                }.also { map.overlays.add(it) }
            }
        }

        // Araç işareti (navigasyon / simülasyon)
        val vehicle = state.vehicle
        if (vehicle == null) {
            vehicleMarker?.let { map.overlays.remove(it) }
            vehicleMarker = null
        } else {
            val marker = vehicleMarker ?: Marker(map).apply {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = ContextCompat.getDrawable(map.context, R.drawable.ic_vehicle_marker)?.mutate()
                setFlat(true)
                isDraggable = false
                title = ""
                setOnMarkerClickListener { _, _ -> true }
            }.also {
                vehicleMarker = it
                map.overlays.add(it)
            }
            marker.position = GeoPoint(vehicle.position.lat, vehicle.position.lng)
            marker.rotation = vehicle.heading
        }

        // Rota sığdırma
        if (state.fitKey != null && state.fitKey != previous?.fitKey && state.fitPoints.size >= 2) {
            val lats = state.fitPoints.map { it.lat }
            val lngs = state.fitPoints.map { it.lng }
            val north = lats.max() + 0.004
            val south = lats.min() - 0.004
            val east = lngs.max() + 0.004
            val west = lngs.min() - 0.004
            // Ekranın üst (arama çubuğu) ve alt (rota paneli) bölümleri için boşluk bırak.
            // İlk yerleşim tamamlanmadan çağrılmaması için post ile geciktirilir.
            map.post {
                map.zoomToBoundingBox(BoundingBox(north, east, south, west), true, 140, 17.0, 700L)
            }
        } else if (state.userFocusKey != previous?.userFocusKey && state.userLocation != null && state.fitKey == previous?.fitKey) {
            // "Konumuma git" veya ilk GPS sabitlemesi: haritayı kullanıcının konumuna kaydır
            map.controller.animateTo(
                GeoPoint(state.userLocation.lat, state.userLocation.lng),
                16.0,
                600L
            )
        }

        // Navigasyonda aracı takip et
        if (state.followVehicle && vehicle != null) {
            if (!lastFollow) {
                map.controller.setZoom(17.0)
            }
            val target = lastCameraTarget
            if (target == null || target.distanceMetersTo(vehicle.position) > 1.5) {
                lastCameraTarget = vehicle.position
                map.controller.animateTo(GeoPoint(vehicle.position.lat, vehicle.position.lng))
            }
        } else if (lastFollow) {
            lastCameraTarget = null
        }
        lastFollow = state.followVehicle

        map.invalidate()
    }
}

/** Jetpack Compose içinde osmdroid haritasını gösteren bileşen. */
@Composable
fun OsmMapView(
    renderState: MapRenderState,
    modifier: Modifier = Modifier,
    mapController: MapController = remember { MapController() },
    onLongPress: ((LatLng) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    mapController.setLongPressHandler(onLongPress)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                minZoomLevel = 4.0
                maxZoomLevel = 19.0
                controller.setZoom(13.5)
                controller.setCenter(GeoPoint(41.0370, 28.9750))
                setUseDataConnection(true)
            }.also { map ->
                mapController.setLongPressHandler(onLongPress)
                mapController.render(map, renderState)
            }
        },
        update = { map ->
            mapController.setLongPressHandler(onLongPress)
            mapController.render(map, renderState)
        }
    )

    DisposableEffect(lifecycleOwner, mapController) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapController.resume()
                Lifecycle.Event.ON_PAUSE -> mapController.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapController.pause()
        }
    }
}
