package app.clipforge.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.clipforge.app.AppSettings
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.design.*
import app.clipforge.core.model.AspectRatio
import app.clipforge.core.model.VideoCodec
import app.clipforge.export.DeviceCaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun SettingsScreen(onHelp: () -> Unit) {
    val ctx = LocalContext.current; val c = (ctx.applicationContext as ClipForgeApp).container
    val scope = rememberCoroutineScope()
    val s by c.settings.flow.collectAsState(AppSettings())
    fun set(f: (AppSettings) -> AppSettings) { scope.launch { c.settings.update(f) } }
    var cacheMb by remember { mutableStateOf(0.0) }
    var projMb by remember { mutableStateOf(0.0) }
    fun measure() { scope.launch(Dispatchers.IO) { cacheMb = ctx.cacheDir.walkTopDown().sumOf { it.length() } / 1_048_576.0; projMb = java.io.File(ctx.filesDir, "projects").walkTopDown().sumOf { it.length() } / 1_048_576.0 } }
    LaunchedEffect(Unit) { measure() }
    val caps = remember { VideoCodec.values().associateWith { DeviceCaps.encoder(it) } }

    Column(Modifier.fillMaxSize().background(Cf.Bg).verticalScroll(rememberScrollState())) {
        CfTopBar("Settings")
        SectionLabel("Editor")
        ToggleRow("Haptic feedback", "Tick when clips snap or are selected", s.haptics) { v -> set { it.copy(haptics = v) } }
        ToggleRow("Snap to edges", "Clips snap to other clips, the playhead and zero", s.snapping) { v -> set { it.copy(snapping = v) } }
        ToggleRow("Timeline thumbnails", "Turn off to save memory on low-end phones", s.thumbnails) { v -> set { it.copy(thumbnails = v) } }
        ToggleRow("Ripple delete", "Deleting a clip closes the gap it leaves", s.rippleDelete) { v -> set { it.copy(rippleDelete = v) } }
        SectionLabel("Preview quality")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(360, 540, 720).forEach { q -> Pill("${q}p", s.previewShortSide == q) { set { it.copy(previewShortSide = q) } } } }
        Text("Preview renders a lower-resolution proxy of the same composition used for export, so editing stays smooth.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp, 6.dp))
        SectionLabel("Defaults for new projects")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { AspectRatio.presets.forEach { a -> Pill(a.label, s.defaultAspect == a.label) { set { it.copy(defaultAspect = a.label) } } } }
        Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(720, 1080, 1440, 2160).forEach { r -> Pill(if (r == 2160) "4K" else "${r}p", s.defaultShortSide == r) { set { it.copy(defaultShortSide = r) } } } }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(24, 30, 60).forEach { f -> Pill("$f fps", s.defaultFps == f) { set { it.copy(defaultFps = f) } } } }
        SectionLabel("This device's encoders")
        VideoCodec.values().forEach { k ->
            val e = caps[k]
            Text(if (e == null) "${k.label}: not available" else "${k.label}: ${e.name} (${if (e.hardware) "hardware" else "software"}) · up to ${e.caps.maxWidth}×${e.caps.maxHeight} · ${e.caps.maxFps} fps",
                style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        Text("These are the limits reported by the phone; real throughput (especially 4K/60) depends on the device.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp, 6.dp))
        SectionLabel("Storage")
        Text("Projects: ${"%.1f".format(projMb)} MB · Cache: ${"%.1f".format(cacheMb)} MB", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
        Row(Modifier.padding(16.dp)) { GhostButton("Clear cache (thumbnails, waveforms, temp exports)") { scope.launch(Dispatchers.IO) { c.thumbnails.trimMemory(); ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }; measure() } } }
        SectionLabel("About")
        Text("ClipForge ${ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp))
        Text("No account · no ads · no analytics · no internet permission. Your media and projects stay on this device.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp, 4.dp))
        Row(Modifier.padding(16.dp)) { GhostButton("Help & tutorials", onClick = onHelp) }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, v: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyMedium); Text(sub, style = MaterialTheme.typography.bodySmall, color = Cf.Muted) }
        Switch(v, onChange)
    }
}
