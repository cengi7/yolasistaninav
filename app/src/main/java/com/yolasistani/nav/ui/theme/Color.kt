package com.yolasistani.nav.ui.theme

import androidx.compose.ui.graphics.Color

// Marka renkleri
val BrandBlue = Color(0xFF1A73E8)
val BrandBlueLight = Color(0xFF8AB4F8)
val RouteSafeBlue = Color(0xFF1A73E8)
val RouteAltGray = Color(0xFF7A8CA3)
val RouteUnsafeRed = Color(0xFFB3261E)

// Trafik renkleri (rota çizgisi): akıcı → hafif → yoğun → ağır
val TrafficGreen = Color(0xFF1E9E57)
val TrafficYellow = Color(0xFFF2C200)
val TrafficOrange = Color(0xFFF57C00)
val TrafficRed = Color(0xFFD93025)

fun trafficColor(level: com.yolasistani.nav.domain.model.TrafficLevel): Color = when (level) {
    com.yolasistani.nav.domain.model.TrafficLevel.FREE_FLOW -> TrafficGreen
    com.yolasistani.nav.domain.model.TrafficLevel.LIGHT -> TrafficYellow
    com.yolasistani.nav.domain.model.TrafficLevel.HEAVY -> TrafficOrange
    com.yolasistani.nav.domain.model.TrafficLevel.SEVERE -> TrafficRed
}

// Uyarı renkleri
val HazardRed = Color(0xFFD93025)
val HazardAmber = Color(0xFFF9AB00)
val SuccessGreen = Color(0xFF0B8043)

// Navigasyon kartı (yüksek kontrast)
val NavCardDay = Color(0xFF0B2B5B)
val NavCardNight = Color(0xFF0A1A33)
val NavOnCard = Color(0xFFFFFFFF)
val NavOnCardMuted = Color(0xFFB7C7E3)
val NavWarningBg = Color(0xFF7A1E12)
val NavWarningText = Color(0xFFFFE3B0)

// Gündüz teması
val DayPrimary = BrandBlue
val DayPrimaryContainer = Color(0xFFD2E3FC)
val DayOnPrimaryContainer = Color(0xFF0B2B5B)
val DayBackground = Color(0xFFF5F8FC)
val DaySurface = Color(0xFFFFFFFF)
val DaySurfaceVariant = Color(0xFFE7EDF5)
val DayOnSurface = Color(0xFF1B1F24)
val DayOnSurfaceVariant = Color(0xFF44506A)
val DayOutline = Color(0xFF8A97AB)

// Gece teması
val NightPrimary = BrandBlueLight
val NightPrimaryContainer = Color(0xFF17427F)
val NightOnPrimaryContainer = Color(0xFFD2E3FC)
val NightBackground = Color(0xFF0E1420)
val NightSurface = Color(0xFF161D2B)
val NightSurfaceVariant = Color(0xFF222C3F)
val NightOnSurface = Color(0xFFE3E8F0)
val NightOnSurfaceVariant = Color(0xFFB7C3D6)
val NightOutline = Color(0xFF8A97AB)
