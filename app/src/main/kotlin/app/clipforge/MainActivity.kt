package app.clipforge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import app.clipforge.core.design.*
import app.clipforge.feature.assets.AssetsScreen
import app.clipforge.feature.editor.EditorScreen
import app.clipforge.feature.export.ExportScreen
import app.clipforge.feature.help.HelpScreen
import app.clipforge.feature.home.HomeScreen
import app.clipforge.feature.projects.CreateProjectScreen
import app.clipforge.feature.projects.ProjectsScreen
import app.clipforge.feature.settings.SettingsScreen

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { ClipForgeTheme { AppNav() } }
    }
}

private data class Tab(val route: String, val label: String, val ic: Ic)
private val tabs = listOf(Tab("home", "Home", Ic.Home), Tab("projects", "Projects", Ic.Film), Tab("assets", "Assets", Ic.Folder), Tab("settings", "Settings", Ic.Sliders))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun AppNav() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route in tabs.map { it.route }
    Scaffold(containerColor = Cf.Bg, contentWindowInsets = WindowInsets(0), bottomBar = {
        if (showBar) NavigationBar(containerColor = Cf.Panel, modifier = Modifier) {
            tabs.forEach { t ->
                NavigationBarItem(selected = route == t.route, onClick = { nav.navigate(t.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true } },
                    icon = { CfIcon(t.ic, if (route == t.route) Cf.Accent else Cf.Muted) }, label = { Text(t.label) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = Cf.Panel2, selectedTextColor = Cf.Accent, unselectedTextColor = Cf.Muted))
            }
        }
    }) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(if (showBar) pad else PaddingValues(0.dp))) {
            composable("home") { HomeScreen(onNew = { nav.navigate("create") }, onOpen = { nav.navigate("editor/$it") }, onProjects = { nav.navigate("projects") }, onHelp = { nav.navigate("help") }) }
            composable("projects") { ProjectsScreen(onOpen = { nav.navigate("editor/$it") }, onNew = { nav.navigate("create") }) }
            composable("assets") { AssetsScreen(onOpenProject = { nav.navigate("editor/$it") }) }
            composable("settings") { SettingsScreen(onHelp = { nav.navigate("help") }) }
            composable("help") { HelpScreen(onBack = { nav.popBackStack() }) }
            composable("create") { CreateProjectScreen(onBack = { nav.popBackStack() }, onCreated = { id -> nav.navigate("editor/$id") { popUpTo("create") { inclusive = true } } }) }
            composable("editor/{id}") { b -> val id = b.arguments!!.getString("id")!!; EditorScreen(id, onBack = { nav.popBackStack() }, onExport = { nav.navigate("export/$id") }) }
            composable("export/{id}") { b -> ExportScreen(b.arguments!!.getString("id")!!, onBack = { nav.popBackStack() }) }
        }
    }
}
