package com.yolasistani.nav.ui.components

import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewConfiguration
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
import com.yolasistani.nav.domain.model.MapStyle
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.abs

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
    /** Değiştiğinde harita konumu (araç varsa araç, yoksa kullanıcı konumu) [recenterZoom] ile ortalar. */
    val recenterKey: Int = 0,
    val recenterZoom: Double = 16.0,
    val vehicle: VehicleMarkerState? = null,
    val fitKey: String? = null,
    val fitPoints: List<LatLng> = emptyList(),
    val followVehicle: Boolean = false,
    /** Harita stili. AUTO buraya çözümlenmiş olarak gelir (STANDART / NIGHT / LIGHT / SATELLITE / TERRAIN). */
    val mapStyle: MapStyle = MapStyle.STANDARD
)

/**
 * {z}/{x}/{y} (ve isteğe bağlı {s} alt alan adı) şablonlu karo adreslerini destekleyen osmdroid karo kaynağı.
 * Varsayılan XYTileSource yalnızca "z/x/y" sırasını bilir; uydu görüntüleri gibi "z/y/x" isteyen
 * servisler için şablon tabanlı bu sınıf kullanılır.
 */
internal class TemplateTileSource(
    name: String,
    zoomMin: Int,
    zoomMax: Int,
    private val urlTemplate: String,
    private val subdomains: List<String>,
    copyright: String
) : OnlineTileSourceBase(name, zoomMin, zoomMax, 256, "", arrayOf(urlTemplate), copyright) {

    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        var url = urlTemplate
            .replace("{z}", z.toString())
            .replace("{x}", x.toString())
            .replace("{y}", y.toString())
        if (subdomains.isNotEmpty()) {
            url = url.replace("{s}", subdomains[(x + y) % subdomains.size])
        }
        return url
    }
}

/** Harita stiline karşılık gelen karo kaynağı ve en yüksek yakınlaştırma seviyesi. */
internal object MapTiles {
    private const val OSM_CREDIT = "© OpenStreetMap katkıcıları"

    /** Klasik OpenStreetMap görünümü. */
    val standard: ITileSource by lazy { TileSourceFactory.MAPNIK }

    // NOT: CARTO basemaps (basemaps.cartocdn.com) 2026'dan itibaren API anahtarı olmadan
    // "API KEY REQUIRED" filigranlı boş karo döndürüyor. Bu yüzden koyu/açık stiller,
    // API anahtarı gerektirmeyen Esri Gray Canvas servislerine taşındı (karo sırası z/y/x).
    // Esri base karoları yazısızdır; sokak/yer adları ayrı "Reference" katmanından gelir
    // (şeffaf PNG) ve MapController bunu ikinci bir TilesOverlay olarak base'in üstüne bindirir.
    private const val ESRI_CREDIT = "© Esri, HERE, Garmin, $OSM_CREDIT"

    /** Koyu zemin üzerinde açık renk sokak yazıları (Esri Dark Gray Canvas — base katmanı). */
    val night: ITileSource by lazy {
        TemplateTileSource(
            name = "EsriDarkGrayBase",
            zoomMin = 0,
            zoomMax = 16,
            urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}",
            subdomains = emptyList(),
            copyright = ESRI_CREDIT
        )
    }

    /** Gece stilinin şeffaf yazı/etiket katmanı. */
    val nightLabels: ITileSource by lazy {
        TemplateTileSource(
            name = "EsriDarkGrayReference",
            zoomMin = 0,
            zoomMax = 16,
            urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile/{z}/{y}/{x}",
            subdomains = emptyList(),
            copyright = ESRI_CREDIT
        )
    }

    /** Sade, az renkli açık harita (Esri Light Gray Canvas — base katmanı). */
    val light: ITileSource by lazy {
        TemplateTileSource(
            name = "EsriLightGrayBase",
            zoomMin = 0,
            zoomMax = 16,
            urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Base/MapServer/tile/{z}/{y}/{x}",
            subdomains = emptyList(),
            copyright = ESRI_CREDIT
        )
    }

    /** Açık stilin şeffaf yazı/etiket katmanı. */
    val lightLabels: ITileSource by lazy {
        TemplateTileSource(
            name = "EsriLightGrayReference",
            zoomMin = 0,
            zoomMax = 16,
            urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Reference/MapServer/tile/{z}/{y}/{x}",
            subdomains = emptyList(),
            copyright = ESRI_CREDIT
        )
    }

    /** Gerçek uydu görüntüsü (Esri World Imagery; karo sırası z/y/x). */
    val satellite: ITileSource by lazy {
        TemplateTileSource(
            name = "EsriWorldImagery",
            zoomMin = 0,
            zoomMax = 19,
            urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
            subdomains = emptyList(),
            copyright = "Uydu görüntüsü © Esri, Maxar, Earthstar Geographics"
        )
    }

    /** Topografik yükselti gölgeli harita (OpenTopoMap). */
    val terrain: ITileSource by lazy {
        TemplateTileSource(
            name = "OpenTopoMap",
            zoomMin = 0,
            zoomMax = 17,
            urlTemplate = "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png",
            subdomains = listOf("a", "b", "c"),
            copyright = "$OSM_CREDIT, SRTM • © OpenTopoMap (CC-BY-SA)"
        )
    }

    fun tileSourceFor(style: MapStyle): ITileSource = when (style) {
        MapStyle.NIGHT -> night
        MapStyle.LIGHT -> light
        MapStyle.SATELLITE -> satellite
        MapStyle.TERRAIN -> terrain
        MapStyle.STANDARD, MapStyle.AUTO -> standard
    }

    /** Base karonun üstüne bindirilecek şeffaf yazı katmanı (yoksa null). */
    fun labelSourceFor(style: MapStyle): ITileSource? = when (style) {
        MapStyle.NIGHT -> nightLabels
        MapStyle.LIGHT -> lightLabels
        else -> null
    }

    fun maxZoomFor(style: MapStyle): Double = when (style) {
        MapStyle.TERRAIN -> 17.0
        MapStyle.SATELLITE -> 19.0
        MapStyle.NIGHT, MapStyle.LIGHT -> 19.0
        MapStyle.STANDARD, MapStyle.AUTO -> 19.0
    }
}

/**
 * osmdroid MapView'ini saran ve overlays'i (rota, tehlike, başlangıç/hedef, araç)
 * verilen [MapRenderState]'e göre güncelleyen denetleyici.
 */
class MapController {

    private var mapView: MapView? = null
    private var lastState: MapRenderState? = null
    private var longPressHandler: ((LatLng) -> Unit)? = null
    private var mapMovedListener: (() -> Unit)? = null
    private var eventsOverlay: MapEventsOverlay? = null
    private var labelOverlay: TilesOverlay? = null
    private var appliedStyle: MapStyle? = null

    private val routeOverlays = mutableListOf<Polyline>()
    private val hazardOverlays = mutableListOf<Marker>()
    private var startMarker: Marker? = null
    private var destinationMarker: Marker? = null
    private var userMarker: Marker? = null
    private var vehicleMarker: Marker? = null
    private var lastCameraTarget: LatLng? = null
    private var lastFollow: Boolean = false

    fun setLongPressHandler(handler: ((LatLng) -> Unit)?) {
        longPressHandler = handler
    }

    /** Kullanıcı haritayı parmakla sürüklediğinde / iki parmakla yakınlaştırdığında tetiklenir. */
    fun setMapMovedListener(listener: (() -> Unit)?) {
        mapMovedListener = listener
    }

    internal fun notifyUserMoved() {
        mapMovedListener?.invoke()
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
        // Yeni MapView örneğine bağlanıldığında stil/katmanlar sıfırdan uygulanmalı
        appliedStyle = null
        labelOverlay = null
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

    /** Harita stilini (karo kaynağını) uygular. Renk filtresi kullanılmaz; koyu görünüm gerçek koyu karolardan gelir. */
    private fun applyStyle(map: MapView, style: MapStyle) {
        if (appliedStyle == style) return
        appliedStyle = style
        // Önceki stilin yazı katmanını kaldır (varsa)
        labelOverlay?.let { overlay ->
            map.overlays.remove(overlay)
            overlay.onDetach(map)
        }
        labelOverlay = null

        map.setTileSource(MapTiles.tileSourceFor(style))
        // Eski sürümlerden kalan koyu renk filtresi kalmasın
        map.overlayManager.tilesOverlay.setColorFilter(null)
        map.maxZoomLevel = MapTiles.maxZoomFor(style)
        if (map.zoomLevelDouble > map.maxZoomLevel) {
            map.controller.setZoom(map.maxZoomLevel)
        }

        // Koyu/açık stillerde sokak adları şeffaf "Reference" katmanından gelir;
        // base karoların hemen üstüne, işaretlerin/rotaların altına ikinci bir TilesOverlay ekle.
        MapTiles.labelSourceFor(style)?.let { labelSource ->
            val provider = MapTileProviderBasic(map.context, labelSource)
            val overlay = TilesOverlay(provider, map.context).apply {
                loadingBackgroundColor = android.graphics.Color.TRANSPARENT
                loadingLineColor = android.graphics.Color.TRANSPARENT
                setHorizontalWrapEnabled(true)
                setVerticalWrapEnabled(true)
            }
            val baseIndex = map.overlays.indexOf(map.overlayManager.tilesOverlay)
            val insertAt = if (baseIndex >= 0) baseIndex + 1 else map.overlays.size
            map.overlays.add(insertAt, overlay)
            labelOverlay = overlay
        }
        map.invalidate()
    }

    fun render(map: MapView, state: MapRenderState) {
        if (mapView !== map) attach(map)
        // Stil kontrolü her render'da yapılır (uygulandıysa anında döner)
        applyStyle(map, state.mapStyle)
        val previous = lastState
        if (state == previous) return
        lastState = state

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

        // Rota sığdırma: yalnızca rota/hedef/araç seçimi değiştiğinde (fitKey değişince) çalışır.
        // GPS noktası hafifçe kaydığında fitKey değişmediği için kullanıcının yakınlaştırması bozulmaz.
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
        }

        // "Konumuma git" / "Beni takip et": aktif rota sığdırma olsa bile haritayı hedefe ortalar
        val recenterTarget = vehicle?.position ?: state.userLocation
        if (state.recenterKey != previous?.recenterKey && recenterTarget != null) {
            map.controller.animateTo(
                GeoPoint(recenterTarget.lat, recenterTarget.lng),
                state.recenterZoom,
                600L
            )
        }

        // Navigasyonda aracı takip et (kullanıcı haritayı sürüklediyse takip duraklar, düğmeyle geri açılır)
        if (state.followVehicle && vehicle != null) {
            if (!lastFollow) {
                lastCameraTarget = vehicle.position
                map.controller.setZoom(17.0)
                map.controller.animateTo(GeoPoint(vehicle.position.lat, vehicle.position.lng))
            } else {
                val target = lastCameraTarget
                if (target == null || target.distanceMetersTo(vehicle.position) > 1.5) {
                    lastCameraTarget = vehicle.position
                    map.controller.animateTo(GeoPoint(vehicle.position.lat, vehicle.position.lng))
                }
            }
        } else if (lastFollow) {
            lastCameraTarget = null
        }
        lastFollow = state.followVehicle

        map.invalidate()
    }
}

/**
 * Jetpack Compose içinde osmdroid haritasını gösteren bileşen.
 * [onMapMoved] kullanıcı haritayı parmakla sürüklediğinde veya iki parmakla yakınlaştırdığında çağrılır
 * (ekranda "konumuma dön / beni takip et" düğmesinin görünmesi için).
 */
@Composable
fun OsmMapView(
    renderState: MapRenderState,
    modifier: Modifier = Modifier,
    mapController: MapController = remember { MapController() },
    onLongPress: ((LatLng) -> Unit)? = null,
    onMapMoved: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    mapController.setLongPressHandler(onLongPress)
    mapController.setMapMovedListener(onMapMoved)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
            val map = object : MapView(ctx) {
                private var downX = 0f
                private var downY = 0f
                private var moved = false

                override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = ev.x
                            downY = ev.y
                            moved = false
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> moved = true
                        MotionEvent.ACTION_MOVE -> {
                            if (ev.pointerCount > 1 || abs(ev.x - downX) > touchSlop || abs(ev.y - downY) > touchSlop) {
                                moved = true
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            if (moved) {
                                moved = false
                                mapController.notifyUserMoved()
                            }
                        }
                    }
                    return super.dispatchTouchEvent(ev)
                }
            }
            map.apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                // Harita yazılarını telefon yoğunluğuna göre büyüt: yakınlaşınca sokak isimleri okunur olur
                setTilesScaledToDpi(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                minZoomLevel = 4.0
                maxZoomLevel = 19.0
                controller.setZoom(13.5)
                controller.setCenter(GeoPoint(41.0370, 28.9750))
                setUseDataConnection(true)
            }.also { m ->
                mapController.setLongPressHandler(onLongPress)
                mapController.setMapMovedListener(onMapMoved)
                mapController.render(m, renderState)
            }
            map
        },
        update = { map ->
            mapController.setLongPressHandler(onLongPress)
            mapController.setMapMovedListener(onMapMoved)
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
