package com.soniq.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.soniq.app.ui.C
import com.soniq.app.ui.CompatScreen
import com.soniq.app.ui.EffectsScreen
import com.soniq.app.ui.EqualizerScreen
import com.soniq.app.ui.HomeScreen
import com.soniq.app.ui.MoreScreen
import com.soniq.app.ui.PresetsScreen
import com.soniq.app.ui.SettingsScreen
import com.soniq.app.ui.SoniqTheme
import com.soniq.app.ui.StudioScreen

class MainActivity : ComponentActivity() {
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SoniqRuntime.ensureInit(this)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { SoniqTheme { Root() } }
    }

    override fun onStart() { super.onStart(); SoniqRuntime.player.uiVisible = true }
    override fun onStop() { SoniqRuntime.player.uiVisible = false; super.onStop() }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val TABS = listOf(
    Tab("home", "Home", Icons.Filled.Home),
    Tab("effects", "Effects", Icons.Filled.Tune),
    Tab("eq", "EQ", Icons.Filled.GraphicEq),
    Tab("presets", "Presets", Icons.Filled.LibraryMusic),
    Tab("more", "More", Icons.Filled.MoreHoriz),
)
private val MORE_ROUTES = setOf("more", "studio", "compat", "settings")

@Composable
private fun Root() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "home"

    Scaffold(
        containerColor = C.Black,
        bottomBar = {
            NavigationBar(containerColor = C.Graphite) {
                TABS.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route || (t.route == "more" && route in MORE_ROUTES),
                        onClick = {
                            nav.navigate(t.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = C.Cyan, selectedTextColor = C.Cyan, indicatorColor = C.SurfaceHi,
                            unselectedIconColor = C.Muted, unselectedTextColor = C.Muted
                        )
                    )
                }
            }
        }
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad).statusBarsPadding()) {
            composable("home") { HomeScreen() }
            composable("effects") { EffectsScreen() }
            composable("eq") { EqualizerScreen() }
            composable("presets") { PresetsScreen() }
            composable("more") { MoreScreen { nav.navigate(it) } }
            composable("studio") { StudioScreen() }
            composable("compat") { CompatScreen() }
            composable("settings") { SettingsScreen() }
        }
    }
}
