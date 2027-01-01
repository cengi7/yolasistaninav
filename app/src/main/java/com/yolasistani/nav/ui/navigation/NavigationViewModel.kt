package com.yolasistani.nav.ui.navigation

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yolasistani.nav.di.NavigationSessionState
import com.yolasistani.nav.di.ServiceLocator
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RouteStep
import com.yolasistani.nav.domain.model.TrafficSpan
import com.yolasistani.nav.domain.model.normalizeHeading
import com.yolasistani.nav.domain.model.polylineLengthMeters
import com.yolasistani.nav.domain.model.routePoseAlongPolyline
import com.yolasistani.nav.domain.model.summarizeAvoidedHazards
import com.yolasistani.nav.domain.model.VehicleProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class NavigationUiState(
    val hasRoute: Boolean = false,
    val destinationName: String = "",
    val routeTitle: String = "",
    val profileBadge: String = "",
    val routeSafe: Boolean = true,
    val avoidedHazardsSummary: String = "",
    val navigationNotice: String? = null,
    val polyline: List<LatLng> = emptyList(),
    val steps: List<RouteStep> = emptyList(),
    val currentStepIndex: Int = 0,
    val distanceAlongMeters: Double = 0.0,
    val totalDistanceMeters: Double = 0.0,
    val totalDurationSeconds: Double = 0.0,
    val position: LatLng = LatLng(0.0, 0.0),
    val heading: Float = 0f,
    val speedKmh: Int = 0,
    val speedLimitKmh: Int = 50,
    val remainingDistanceMeters: Double = 0.0,
    val remainingDurationSeconds: Double = 0.0,
    val etaEpochMillis: Long = 0L,
    val distanceToNextManeuver: Double = 0.0,
    val nextManeuver: ManeuverType = ManeuverType.DEPART,
    val nextInstruction: String = "",
    val nextRoadName: String = "",
    val currentRoadName: String = "",
    val warningMessage: String? = null,
    val isSimulating: Boolean = false,
    val isFinished: Boolean = false,
    val voiceEnabled: Boolean = true,
    val followVehicle: Boolean = true,
    /** "Beni takip et" düğmesine basıldığında artar; harita aracın konumuna anında ortalanır. */
    val recenterKey: Int = 0,
    val isUsingGps: Boolean = false,
    /** Rota için gerçek trafik renk parçaları (yoksa boş → rota mavi çizilir). */
    val trafficSpans: List<TrafficSpan> = emptyList()
) {
    val progress: Float
        get() = if (totalDistanceMeters > 0.0) {
            (distanceAlongMeters / totalDistanceMeters).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

class NavigationViewModel(application: Application) : AndroidViewModel(application) {

    private val session = ServiceLocator.navigationSession
    private val tts = ServiceLocator.ttsManager

    private val _uiState = MutableStateFlow(NavigationUiState())
    val uiState: StateFlow<NavigationUiState> = _uiState.asStateFlow()

    private var route: RouteOption? = null
    private var profile: VehicleProfile? = null
    private var stepStarts: List<Double> = emptyList()
    private var totalDistance: Double = 0.0
    private var polylineGeomLength: Double = 0.0

    private var simulationJob: Job? = null
    private var gpsJob: Job? = null
    private var gpsActive: Boolean = false
    private var screenStarted: Boolean = false

    /**
     * GPS modunda rota üzerinde en son bulunulan geometrik mesafe (metre).
     * U dönüşlerinde gidiş ve dönüş yönü aynı yoldan geçtiği için izdüşüm belirsizleşir;
     * bu değer, ilerlemenin geriye sıçramaması için ipucu olarak kullanılır.
     */
    private var lastAlongMeters: Double? = null
    /** GPS modunda son geçerli yön; konum/yön bilgisi geçici olarak kaybolursa ok sıçramasın. */
    private var lastGpsHeading: Float? = null

    private var warnedStep: Int = -1
    private var announcedApproachStep: Int = -1
    private var announcedNowStep: Int = -1

    init {
        val snapshot = session.state.value
        val loadedRoute = snapshot.route
        if (loadedRoute == null) {
            _uiState.value = NavigationUiState(hasRoute = false)
        } else {
            route = loadedRoute
            profile = snapshot.profile
            val steps = loadedRoute.steps
            var running = 0.0
            val starts = ArrayList<Double>(steps.size)
            steps.forEach { step ->
                starts.add(running)
                running += step.distanceMeters
            }
            stepStarts = starts
            totalDistance = running
            polylineGeomLength = polylineLengthMeters(loadedRoute.polyline)
            _uiState.value = createInitialState(snapshot, loadedRoute)
        }
    }

    /** Ekran açıldığında bir kez çağrılır: simülasyonu veya gerçek GPS takibini başlatır. */
    fun onScreenStarted() {
        if (screenStarted) return
        screenStarted = true
        val loadedRoute = route ?: return
        tts.isEnabled = _uiState.value.voiceEnabled
        val snapshot = session.state.value
        if (snapshot.startSimulation) {
            startSimulation()
        } else {
            speak("Navigasyon başladı. ${loadedRoute.title}. ${_uiState.value.steps.firstOrNull()?.instruction.orEmpty()}")
            announceAvoidedNotice()
            if (!startRealLocation()) {
                _uiState.update {
                    it.copy(
                        warningMessage = "Konum izni verilmedi veya konum kapalı. Rotayı Simüle Et ile test edebilirsiniz."
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Simülasyon
    // ------------------------------------------------------------------

    fun startSimulation() {
        if (route == null) return
        if (simulationJob?.isActive == true) return
        stopGps()
        lastAlongMeters = null
        lastGpsHeading = null

        if (_uiState.value.isFinished) {
            resetAnnouncementFlags()
            val snapshot = session.state.value
            val loadedRoute = route ?: return
            _uiState.value = createInitialState(snapshot, loadedRoute)
        }

        _uiState.update { it.copy(isSimulating = true, isFinished = false, speedKmh = 0, isUsingGps = false) }
        val state = _uiState.value
        speak("Simülasyon başladı. ${state.routeTitle}. ${state.steps.firstOrNull()?.instruction.orEmpty()}")
        announceAvoidedNotice()

        simulationJob = viewModelScope.launch {
            val tickMs = 100L
            val timeScale = 8.0 // gerçek zamanın 8 katı: 10 km'lik rota ~1,5-2 dakikada tamamlanır
            var lastFrame = System.nanoTime()
            while (isActive && _uiState.value.isSimulating) {
                delay(tickMs)
                val now = System.nanoTime()
                val dtSeconds = ((now - lastFrame) / 1_000_000_000.0).coerceIn(0.01, 0.5)
                lastFrame = now

                val current = _uiState.value
                val currentStep = current.steps.getOrNull(current.currentStepIndex)
                val targetSpeed = (currentStep?.speedLimitKmh ?: 40).coerceIn(20, 90).toFloat()
                val easing = (dtSeconds * 1.8).toFloat().coerceIn(0f, 1f)
                val newSpeed = (current.speedKmh + (targetSpeed - current.speedKmh) * easing).coerceAtLeast(0f)
                val moved = newSpeed / 3.6 * dtSeconds * timeScale
                val nextDistance = (current.distanceAlongMeters + moved).coerceAtMost(totalDistance)

                val newState = derive(current, nextDistance, newSpeed.roundToInt())
                _uiState.value = newState
                handleAnnouncements(newState)

                if (newState.isFinished) {
                    _uiState.update { it.copy(isSimulating = false, speedKmh = 0) }
                    speak("Hedefe ulaştınız. ${newState.destinationName}. İyi yolculuklar.")
                    break
                }
            }
        }
    }

    fun pauseSimulation() {
        simulationJob?.cancel()
        simulationJob = null
        _uiState.update { it.copy(isSimulating = false, speedKmh = 0) }
        tts.stop()
    }

    fun toggleSimulation() {
        if (_uiState.value.isSimulating) pauseSimulation() else startSimulation()
    }

    // ------------------------------------------------------------------
    // Gerçek konum takibi (GPS)
    // ------------------------------------------------------------------

    fun startRealLocation(): Boolean {
        if (route == null) return false
        if (!hasLocationPermission()) return false
        // Ana ekranla aynı paylaşılan izleyici: Play Services Fused Location + yedek LocationManager
        val tracker = ServiceLocator.locationTracker
        if (!runCatching { tracker.start() }.getOrDefault(false)) return false
        startGpsCollector(tracker)
        gpsActive = true
        lastAlongMeters = null
        lastGpsHeading = null
        _uiState.update { it.copy(isUsingGps = true) }
        return true
    }

    private fun startGpsCollector(tracker: com.yolasistani.nav.data.location.DeviceLocationTracker) {
        if (gpsJob?.isActive == true) return
        gpsJob = viewModelScope.launch {
            tracker.location.collect { fix ->
                if (fix != null) {
                    onLocationUpdate(
                        lat = fix.position.lat,
                        lng = fix.position.lng,
                        speedMps = fix.speedMps,
                        bearingDegrees = fix.bearingDegrees
                    )
                }
            }
        }
    }

    private fun stopGps() {
        gpsJob?.cancel()
        gpsJob = null
        // Paylaşılan izleyici durdurulmaz: ana ekran da aynı konum akışını kullanıyor
        gpsActive = false
        if (_uiState.value.isUsingGps) _uiState.update { it.copy(isUsingGps = false) }
    }

    private fun hasLocationPermission(): Boolean {
        val app = getApplication<Application>()
        val fine = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun onLocationUpdate(lat: Double, lng: Double, speedMps: Float?, bearingDegrees: Float?) {
        val current = _uiState.value
        if (current.isSimulating || route == null || current.isFinished) return

        val (along, lateral) = projectOntoPolyline(current.polyline, LatLng(lat, lng), lastAlongMeters)
        lastAlongMeters = along
        val speedKmh = if (speedMps != null) (speedMps * 3.6f).roundToInt().coerceIn(0, 160) else current.speedKmh
        val nextDistance = (along / polylineGeomLength.coerceAtLeast(1.0) * totalDistance).coerceIn(0.0, totalDistance)

        // Yön: rota üzerindeyken her zaman rota geometrisinden alınır. GPS'in bildirdiği yön
        // (bearing) düşük hızlarda ve U dönüşlerinde eski yönü göstermeye devam eder; bu yüzden
        // rotadan çıkılmadıkça kullanılmaz. Rotadan çıkınca, hareket varsa GPS yönüne geçilir.
        val onRoute = lateral <= 50.0
        val gpsMoving = speedMps != null && speedMps >= 1.5f
        val gpsHeading = if (bearingDegrees != null && gpsMoving) normalizeHeading(bearingDegrees.toDouble()) else null
        val headingOverride: Float? = when {
            onRoute -> null
            gpsHeading != null -> gpsHeading.also { lastGpsHeading = it }
            else -> lastGpsHeading ?: current.heading
        }

        val newState = derive(
            base = current,
            distanceAlong = nextDistance,
            speedKmh = speedKmh,
            pose = LatLng(lat, lng),
            headingOverride = headingOverride
        )
        val offRoute = lateral > 60.0
        _uiState.value = newState.copy(
            warningMessage = if (offRoute) "Rota dışındasınız: güzergâha dönmek için rotayı takip edin" else newState.warningMessage
        )
        handleAnnouncements(newState)

        if (newState.isFinished) {
            stopGps()
            _uiState.update { it.copy(speedKmh = 0) }
            speak("Hedefe ulaştınız. ${newState.destinationName}. İyi yolculuklar.")
        }
    }

    // ------------------------------------------------------------------
    // Ses ve oturum
    // ------------------------------------------------------------------

    fun toggleVoice() {
        val enabled = !_uiState.value.voiceEnabled
        _uiState.update { it.copy(voiceEnabled = enabled) }
        tts.isEnabled = enabled
        if (!enabled) {
            tts.stop()
        } else {
            tts.speak("Sesli yönlendirme açık")
        }
    }

    /** Kullanıcı navigasyon sırasında haritayı elle sürükledi / yakınlaştırdı: otomatik takip duraklar. */
    fun onMapPanned() {
        val state = _uiState.value
        if (state.hasRoute && state.followVehicle) {
            _uiState.update { it.copy(followVehicle = false) }
        }
    }

    /** "Beni takip et" düğmesi: haritayı aracın konumuna ortalar ve otomatik takibi geri açar. */
    fun resumeFollow() {
        _uiState.update { it.copy(followVehicle = true, recenterKey = it.recenterKey + 1) }
    }

    /** Kullanıcı konum iznini verdikten sonra gerçek konum takibini başlatmayı dener. */
    fun onLocationPermissionResult(granted: Boolean) {
        if (!granted || !screenStarted || _uiState.value.isSimulating) return
        if (startRealLocation()) {
            _uiState.update { it.copy(warningMessage = null) }
        }
    }

    private fun speak(text: String) {
        if (text.isBlank()) return
        if (!_uiState.value.voiceEnabled) return
        tts.speak(text)
    }

    private fun announceAvoidedNotice() {
        _uiState.value.navigationNotice?.let { speak(it) }
    }

    fun exitNavigation() {
        simulationJob?.cancel()
        simulationJob = null
        stopGps()
        tts.stop()
        session.clear()
    }

    override fun onCleared() {
        simulationJob?.cancel()
        simulationJob = null
        stopGps()
        tts.stop()
        super.onCleared()
    }

    // ------------------------------------------------------------------
    // Yardımcı hesaplamalar
    // ------------------------------------------------------------------

    private fun resetAnnouncementFlags() {
        warnedStep = -1
        announcedApproachStep = -1
        announcedNowStep = -1
    }

    private fun createInitialState(snapshot: NavigationSessionState, loadedRoute: RouteOption): NavigationUiState {
        val avoidedSummary = if (loadedRoute.avoidedHazards.isNotEmpty()) {
            summarizeAvoidedHazards(loadedRoute.avoidedHazards)
        } else {
            ""
        }
        val notice = if (avoidedSummary.isNotEmpty()) {
            "Dikkat: $avoidedSummary. Bu nedenle güvenli alternatif rotaya yönlendirildiniz."
        } else {
            null
        }
        val base = NavigationUiState(
            hasRoute = true,
            destinationName = snapshot.destinationName,
            routeTitle = loadedRoute.title,
            profileBadge = snapshot.profile?.badge.orEmpty(),
            routeSafe = loadedRoute.isSafeForVehicle,
            avoidedHazardsSummary = avoidedSummary,
            navigationNotice = notice,
            polyline = loadedRoute.polyline,
            steps = loadedRoute.steps,
            totalDistanceMeters = totalDistance,
            totalDurationSeconds = loadedRoute.durationSeconds,
            speedLimitKmh = loadedRoute.steps.firstOrNull()?.speedLimitKmh ?: 50,
            voiceEnabled = _uiState.value.voiceEnabled,
            trafficSpans = loadedRoute.trafficSpans
        )
        return derive(base, 0.0, 0)
    }

    /** Rota üzerindeki mesafeye göre tüm navigasyon göstergelerini hesaplar. */
    private fun derive(
        base: NavigationUiState,
        distanceAlong: Double,
        speedKmh: Int,
        pose: LatLng? = null,
        headingOverride: Float? = null
    ): NavigationUiState {
        val steps = base.steps
        if (steps.isEmpty() || totalDistance <= 0.0) {
            return base.copy(
                distanceAlongMeters = 0.0,
                speedKmh = speedKmh,
                isFinished = totalDistance <= 0.0
            )
        }

        val clamped = distanceAlong.coerceIn(0.0, totalDistance)
        var idx = 0
        for (i in steps.indices) {
            if (stepStarts.getOrElse(i) { totalDistance } <= clamped + 1e-6) idx = i else break
        }
        idx = idx.coerceIn(0, steps.lastIndex)

        val lastIndex = steps.lastIndex
        val isArrive = idx >= lastIndex
        val currentStep = steps[idx]
        val nextIndex = (idx + 1).coerceAtMost(lastIndex)
        val nextStep = steps[nextIndex]

        val distanceToNext = if (isArrive) {
            0.0
        } else {
            (stepStarts.getOrElse(nextIndex) { totalDistance } - clamped).coerceAtLeast(0.0)
        }

        // Geometrik konum: adım mesafeleriyle orantılı olarak poligon üzerinde ilerle
        val geometryDistance = if (totalDistance > 0.0) {
            clamped / totalDistance * polylineGeomLength
        } else {
            0.0
        }
        // Konum + yön: yön, önümüzdeki birkaç metrelik güzergâha da bakılarak hesaplanır;
        // böylece ok dönüşlere gelmeden doğru yöne döner ve U dönüşünde yanlış yönü göstermez.
        val routePose = routePoseAlongPolyline(base.polyline, geometryDistance)
        val geomPos = routePose.position
        val position = pose ?: geomPos
        val heading = headingOverride ?: routePose.heading

        // Kalan süre: mevcut adımın kalan kısmı + sonraki adımlar
        var remainingDuration = 0.0
        for (i in idx until steps.size) {
            val step = steps[i]
            if (i == idx) {
                val stepStart = stepStarts.getOrElse(i) { 0.0 }
                val fraction = if (step.distanceMeters > 0.0) {
                    ((clamped - stepStart) / step.distanceMeters).coerceIn(0.0, 1.0)
                } else {
                    1.0
                }
                remainingDuration += step.durationSeconds * (1.0 - fraction)
            } else {
                remainingDuration += step.durationSeconds
            }
        }
        val remainingDistance = (totalDistance - clamped).coerceAtLeast(0.0)

        val finished = clamped >= totalDistance - 0.5
        val nextManeuver = if (isArrive) ManeuverType.ARRIVE else nextStep.maneuver
        val nextInstruction = if (isArrive) {
            "Hedefe ulaştınız: ${base.destinationName}"
        } else {
            nextStep.instruction
        }
        val nextRoadName = if (isArrive) base.destinationName else nextStep.roadName

        val warning = currentStep.warnings.firstOrNull()

        return base.copy(
            currentStepIndex = idx,
            distanceAlongMeters = clamped,
            position = position,
            heading = heading,
            speedKmh = speedKmh,
            speedLimitKmh = currentStep.speedLimitKmh,
            remainingDistanceMeters = remainingDistance,
            remainingDurationSeconds = remainingDuration,
            etaEpochMillis = System.currentTimeMillis() + (remainingDuration * 1000).toLong(),
            distanceToNextManeuver = distanceToNext,
            nextManeuver = nextManeuver,
            nextInstruction = nextInstruction,
            nextRoadName = nextRoadName,
            currentRoadName = currentStep.roadName,
            warningMessage = warning,
            isFinished = finished
        )
    }

    /** Adım geçişlerinde ve tehlike / manevra yaklaşımlarında Türkçe sesli anons yapar. */
    private fun handleAnnouncements(state: NavigationUiState) {
        val steps = state.steps
        if (steps.isEmpty() || state.isFinished) return
        val idx = state.currentStepIndex

        // Yeni adıma girildi: o adımdaki tehlike uyarılarını anons et
        if (idx != warnedStep) {
            warnedStep = idx
            val warnings = steps.getOrNull(idx)?.warnings.orEmpty()
            if (warnings.isNotEmpty()) {
                speak("Dikkat, ${warnings.first()}")
            }
        }

        val nextIdx = idx + 1
        if (nextIdx <= steps.lastIndex) {
            val nextStep = steps[nextIdx]
            if (nextStep.maneuver != ManeuverType.ARRIVE) {
                if (state.distanceToNextManeuver <= 400.0 && announcedApproachStep < nextIdx) {
                    announcedApproachStep = nextIdx
                    speak("${state.distanceToNextManeuver.roundToInt()} metre sonra: ${nextStep.instruction}")
                }
                if (state.distanceToNextManeuver <= 70.0 && announcedNowStep < nextIdx) {
                    announcedNowStep = nextIdx
                    speak("Şimdi: ${nextStep.instruction}")
                }
            } else if (state.distanceToNextManeuver <= 150.0 && announcedNowStep < nextIdx) {
                announcedNowStep = nextIdx
                speak("Hedefe yaklaşıyorsunuz: ${state.destinationName}")
            }
        }
    }

    /**
     * Bir noktayı poligona iz düşürür: (poligon üzerindeki mesafe, yanal sapma).
     *
     * [expectedAlong] verilmişse (GPS modunda önceki ilerleme) ve noktaya neredeyse aynı uzaklıkta
     * birden fazla parça varsa — örneğin U dönüşünde olduğu gibi gidiş ve dönüş aynı sokaktan
     * geçiyorsa — ilerlemeyi geriye sıçratmayan, önde olan parça seçilir.
     */
    private fun projectOntoPolyline(
        polyline: List<LatLng>,
        point: LatLng,
        expectedAlong: Double? = null
    ): Pair<Double, Double> {
        if (polyline.isEmpty()) return 0.0 to Double.MAX_VALUE
        if (polyline.size == 1) return 0.0 to polyline[0].distanceMetersTo(point)

        val candidates = ArrayList<Pair<Double, Double>>()
        var bestLateral = Double.MAX_VALUE
        var cumulative = 0.0
        val metersPerLat = 110_540.0
        val metersPerLng = 111_320.0 * cos(Math.toRadians(point.lat))

        for (i in 0 until polyline.size - 1) {
            val a = polyline[i]
            val b = polyline[i + 1]
            val ax = (a.lng - point.lng) * metersPerLng
            val ay = (a.lat - point.lat) * metersPerLat
            val bx = (b.lng - point.lng) * metersPerLng
            val by = (b.lat - point.lat) * metersPerLat
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val segLen = a.distanceMetersTo(b)
            val t = if (len2 <= 1e-9) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val cx = ax + dx * t
            val cy = ay + dy * t
            val lateral = sqrt(cx * cx + cy * cy)
            if (lateral < bestLateral) bestLateral = lateral
            candidates.add((cumulative + segLen * t) to lateral)
            cumulative += segLen
        }
        if (candidates.isEmpty()) return 0.0 to bestLateral

        if (expectedAlong == null) {
            return candidates.minByOrNull { it.second } ?: (0.0 to bestLateral)
        }
        // Neredeyse aynı yanal sapmayı veren parçalar (üst üste binen U dönüşü yolu) arasından,
        // ilerlemeyi geriye sıçratmayan en öndeki parça seçilir. Örn. U dönüşünde gidiş parçası
        // 510 m, dönüş parçası 690 m gösteriyorsa 690 m seçilir.
        val near = candidates.filter { it.second <= bestLateral + 5.0 }
        val maxStepMeters = 100.0
        val reachable = near.filter { it.first <= expectedAlong + maxStepMeters }
        val chosen = reachable.maxByOrNull { it.first }
            ?: near.minByOrNull { abs(it.first - expectedAlong) }
        return chosen ?: candidates.minByOrNull { it.second } ?: (0.0 to bestLateral)
    }
}
