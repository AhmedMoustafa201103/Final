package com.example.homepet.ui

import android.app.Application
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.homepet.R
import com.example.homepet.ui.components.MimoBottomNavigation
import com.example.homepet.ui.components.MimoNavItem
import com.example.homepet.ui.theme.LocalReduceMotion
import com.example.homepet.ui.theme.MimoTheme
import com.example.homepet.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Persists the appearance choice (System / Light / Dark). */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("mimo_ui", Context.MODE_PRIVATE)
    private val _mode = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", null) ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM)
    )
    val themeMode = _mode.asStateFlow()
    fun setThemeMode(m: ThemeMode) { _mode.value = m; prefs.edit().putString("theme_mode", m.name).apply() }
}

private val NAV_ITEMS = listOf(
    MimoNavItem("home", R.string.nav_home, Icons.Outlined.Home, Icons.Filled.Home),
    MimoNavItem("library", R.string.nav_library, Icons.Outlined.LibraryBooks, Icons.Filled.LibraryBooks),
    MimoNavItem("settings", R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings)
)

private fun NavHostController.goTopLevel(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun MimoApp(appVm: AppViewModel = viewModel()) {
    val mode by appVm.themeMode.collectAsStateWithLifecycle()
    MimoTheme(mode) {
        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route
        val topLevel = NAV_ITEMS.any { it.route == route }
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val show: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        val reduce = LocalReduceMotion.current

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                AnimatedVisibility(
                    visible = topLevel,
                    enter = if (reduce) EnterTransition.None else fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 2 },
                    exit = if (reduce) ExitTransition.None else fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 }
                ) { MimoBottomNavigation(NAV_ITEMS, route) { nav.goTopLevel(it) } }
            }
        ) { pad ->
            NavHost(
                nav, startDestination = "home", modifier = Modifier.padding(pad),
                enterTransition = { if (reduce) EnterTransition.None else fadeIn(tween(220)) },
                exitTransition = { if (reduce) ExitTransition.None else fadeOut(tween(120)) },
                popEnterTransition = { if (reduce) EnterTransition.None else fadeIn(tween(220)) },
                popExitTransition = { if (reduce) ExitTransition.None else fadeOut(tween(120)) }
            ) {
                composable("home") { HomeScreen({ nav.goTopLevel("library") }, { nav.goTopLevel("settings") }) }
                composable("library") { LibraryScreen({ id -> nav.navigate("editor/$id") }, show) }
                composable("settings") { SettingsScreen(mode, appVm::setThemeMode, show) }
                composable("editor/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                    EditorScreen({ nav.popBackStack() }, show)
                }
            }
        }
    }
}
