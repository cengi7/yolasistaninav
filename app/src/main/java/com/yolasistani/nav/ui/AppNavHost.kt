package com.yolasistani.nav.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.ui.home.HomeScreen
import com.yolasistani.nav.ui.home.HomeViewModel
import com.yolasistani.nav.ui.navigation.NavigationScreen
import com.yolasistani.nav.ui.navigation.NavigationViewModel

private const val ROUTE_HOME = "home"
private const val ROUTE_NAVIGATION = "navigation"

/** Uygulamanın ekran akışı: Ana harita/arama → Aktif navigasyon. */
@Composable
fun AppNavHost(darkTheme: Boolean, mapStyle: MapStyle) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME
    ) {
        composable(ROUTE_HOME) {
            val viewModel: HomeViewModel = viewModel()
            HomeScreen(
                viewModel = viewModel,
                darkTheme = darkTheme,
                mapStyle = mapStyle,
                onStartNavigation = {
                    navController.navigate(ROUTE_NAVIGATION) {
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(ROUTE_NAVIGATION) {
            val viewModel: NavigationViewModel = viewModel()
            NavigationScreen(
                viewModel = viewModel,
                darkTheme = darkTheme,
                mapStyle = mapStyle,
                onExit = {
                    navController.popBackStack()
                }
            )
        }
    }
}
