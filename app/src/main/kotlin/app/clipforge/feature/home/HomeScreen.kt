package app.clipforge.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.common.formatTime
import app.clipforge.core.design.*
import app.clipforge.core.model.MediaAsset
import app.clipforge.core.model.MediaKind
import app.clipforge.core.storage.ProjectSummary
import app.clipforge.feature.projects.ProjectThumb
import app.clipforge.feature.projects.relativeTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun HomeScreen(onNew: () -> Unit, onOpen: (String) -> Unit, onProjects: () -> Unit, onHelp: () -> Unit) {
    val ctx = LocalContext.current; val c = (ctx.applicationContext as ClipForgeApp).container
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf<List<ProjectSummary>>(emptyList()) }
    val exported by c.settings.exportedIds.collectAsState(emptySet())
    var loaded by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        scope.launch { projects = withContext(Dispatchers.IO) { c.store.list() }; loaded = true }
        onPauseOrDispose { }
    }
    fun quick(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val st = c.settings.flow.first()
            val p = withContext(Dispatchers.IO) { c.store.create("Project ${(c.store.list().size + 1)}", app.clipforge.app.aspectFromLabel(st.defaultAspect)).let { p -> p.copy(export = p.export.copy(shortSide = st.defaultShortSide, fps = st.defaultFps, codec = st.defaultCodec)).also { c.store.save(it) } } }
            c.pendingImports[p.id] = uris; withContext(Dispatchers.Main) { onOpen(p.id) }
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { quick(it) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { quick(it) }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { quick(it) }

    Column(Modifier.fillMaxSize().background(Cf.Bg).verticalScroll(rememberScrollState()).statusBarsPadding().padding(bottom = 16.dp)) {
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ClipForge", style = MaterialTheme.typography.headlineMedium)
                Text("Offline video studio · nothing leaves your phone", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
            }
        }
        Box(Modifier.padding(20.dp).fillMaxWidth().height(110.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF1B3B78), Color(0xFF5B3DB8), Color(0xFFB8345A)))).clickable(onClick = onNew).padding(20.dp)) {
            Column(Modifier.align(Alignment.CenterStart)) { Text("New project", style = MaterialTheme.typography.titleLarge, color = Color.White); Text("Pick an aspect ratio and start cutting", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f)) }
            CfIcon(Ic.Plus, Color.White, 36.dp, Modifier.align(Alignment.CenterEnd))
        }
        SectionLabel("Quick import")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickTile(Ic.Film, "Video", Modifier.weight(1f)) { pickVideo.launch(arrayOf("video/*")) }
            QuickTile(Ic.Image, "Image", Modifier.weight(1f)) { pickImage.launch(arrayOf("image/*")) }
            QuickTile(Ic.Music, "Audio", Modifier.weight(1f)) { pickAudio.launch(arrayOf("audio/*")) }
            QuickTile(Ic.Help, "Help", Modifier.weight(1f), onHelp)
        }
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) { SectionLabel("Recent projects", Modifier.weight(1f)); if (projects.isNotEmpty()) TextButton(onProjects) { Text("See all") } }
        if (loaded && projects.isEmpty()) EmptyState("No projects yet", "Create one, or use Quick import above.") { GradientButton("New project", onClick = onNew) }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(projects.take(8), key = { it.id }) { p -> ProjectCard(p, c.thumbnails, onClick = { onOpen(p.id) }) }
        }
        val drafts = projects.filter { it.id !in exported && !it.corrupted }
        if (drafts.isNotEmpty()) {
            SectionLabel("Drafts — not exported yet")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                drafts.take(4).forEach { p ->
                    CfCard(Modifier.fillMaxWidth(), onClick = { onOpen(p.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1); Text("${p.clipCount} clip${if (p.clipCount == 1) "" else "s"} · ${formatTime(p.durationUs)} · edited ${relativeTime(p.modifiedAt)}", style = MaterialTheme.typography.bodySmall, color = Cf.Muted) }
                            CfIcon(Ic.Back, Cf.Muted, 18.dp, Modifier)
                        }
                    }
                }
            }
        }
        SectionLabel("Learn")
        CfCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), onClick = onHelp) {
            Text("Quick tutorials", style = MaterialTheme.typography.titleMedium)
            Text("Trimming, transitions, voice-over and export tips — bundled in the app, no internet needed.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
        }
    }
}

@Composable
private fun QuickTile(ic: Ic, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Cf.Panel).border(1.dp, Cf.Line, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CfIcon(ic, Cf.Accent, 26.dp); Spacer(Modifier.height(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ProjectCard(p: ProjectSummary, thumbs: app.clipforge.media.ThumbnailCache, onClick: () -> Unit) {
    Column(Modifier.width(168.dp).clip(RoundedCornerShape(14.dp)).background(Cf.Panel).border(1.dp, Cf.Line, RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        ProjectThumb(p, thumbs, Modifier.fillMaxWidth().height(96.dp))
        Column(Modifier.padding(10.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(if (p.corrupted) "Unreadable" else "${formatTime(p.durationUs)} · ${p.aspect.label}", style = MaterialTheme.typography.bodySmall, color = if (p.corrupted) Cf.Danger else Cf.Muted)
        }
    }
}
