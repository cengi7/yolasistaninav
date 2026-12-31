package com.yolasistani.nav

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yolasistani.nav.di.ServiceLocator
import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.domain.model.ThemeMode
import com.yolasistani.nav.domain.model.resolveMapStyle
import com.yolasistani.nav.ui.AppNavHost
import com.yolasistani.nav.ui.theme.YolAsistaniTheme
import com.yolasistani.nav.ui.theme.resolveDarkTheme
import kotlinx.coroutines.delay
import java.util.Calendar

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by ServiceLocator.settingsRepository.observeThemeMode()
                .collectAsStateWithLifecycle(initialValue = ThemeMode.AUTO)
            val mapStylePreference by ServiceLocator.settingsRepository.observeMapStyle()
                .collectAsStateWithLifecycle(initialValue = MapStyle.AUTO)

            // Otomatik gece modu için saat başı güncellenen saat bilgisi
            var hourOfDay by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(60_000L)
                    hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                }
            }

            val darkTheme = resolveDarkTheme(
                mode = themeMode,
                systemDark = isSystemInDarkTheme(),
                hourOfDay = hourOfDay
            )
            YolAsistaniTheme(darkTheme = darkTheme) {
                AppNavHost(
                    darkTheme = darkTheme,
                    mapStyle = resolveMapStyle(mapStylePreference, darkTheme)
                )
            }
        }
    }
}
