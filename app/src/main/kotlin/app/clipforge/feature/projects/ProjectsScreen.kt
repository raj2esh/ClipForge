package app.clipforge.feature.projects

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.common.formatTime
import app.clipforge.core.design.*
import app.clipforge.core.model.MediaKind
import app.clipforge.core.storage.ProjectStore
import app.clipforge.core.storage.ProjectSummary
import app.clipforge.feature.editor.RenameDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun relativeTime(ts: Long): String {
    val d = System.currentTimeMillis() - ts
    return when { d < 60_000 -> "just now"; d < 3_600_000 -> "${d / 60_000} min ago"; d < 86_400_000 -> "${d / 3_600_000} h ago"; d < 7 * 86_400_000L -> "${d / 86_400_000} d ago"
        else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ts)) }
}

/** First-frame thumbnail of a project (cached, bounded). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ProjectThumb(p: ProjectSummary, thumbs: app.clipforge.media.ThumbnailCache, modifier: Modifier) {
    val c = (LocalContext.current.applicationContext as ClipForgeApp).container
    var img by remember(p.id, p.modifiedAt) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(p.id, p.modifiedAt) {
        val proj = withContext(Dispatchers.IO) { (c.store.load(p.id) as? ProjectStore.LoadResult.Ok)?.project } ?: return@LaunchedEffect
        val clip = proj.tracks.filter { it.kind == app.clipforge.core.model.TrackKind.VIDEO }.flatMap { it.sortedClips }.firstOrNull() ?: return@LaunchedEffect
        val a = proj.asset(clip.assetId) ?: return@LaunchedEffect
        img = thumbs.get(a, if (a.kind == MediaKind.IMAGE) 0 else clip.sourceInUs, 160)?.asImageBitmap()
    }
    Box(modifier.background(Brush2), contentAlignment = Alignment.Center) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: CfIcon(if (p.corrupted) Ic.Warning else Ic.Film, if (p.corrupted) Cf.Danger else Cf.Muted, 28.dp)
    }
}
private val Brush2 = Color(0xFF1B1F27)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ProjectsScreen(onOpen: (String) -> Unit, onNew: () -> Unit) {
    val c = (LocalContext.current.applicationContext as ClipForgeApp).container
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<ProjectSummary>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<ProjectSummary?>(null) }
    var renameFor by remember { mutableStateOf<ProjectSummary?>(null) }
    var deleteFor by remember { mutableStateOf<ProjectSummary?>(null) }
    fun reload() { scope.launch { list = withContext(Dispatchers.IO) { c.store.list() }; loaded = true } }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { reload(); onPauseOrDispose { } }

    Column(Modifier.fillMaxSize().background(Cf.Bg)) {
        CfTopBar("Projects") { GradientButton("New", modifier = Modifier.height(36.dp).padding(end = 8.dp), onClick = onNew) }
        if (loaded && list.isEmpty()) EmptyState("No projects yet", "Create a project to start editing.") { GradientButton("New project", onClick = onNew) }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Cf.Panel).border(1.dp, Cf.Line, RoundedCornerShape(14.dp)).clickable { if (p.corrupted) menuFor = p else onOpen(p.id) }, verticalAlignment = Alignment.CenterVertically) {
                    ProjectThumb(p, c.thumbnails, Modifier.size(width = 120.dp, height = 76.dp))
                    Column(Modifier.weight(1f).padding(12.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(if (p.corrupted) "Unreadable project file" else "${p.clipCount} clips · ${formatTime(p.durationUs)} · ${p.aspect.label}", style = MaterialTheme.typography.bodySmall, color = if (p.corrupted) Cf.Danger else Cf.Muted)
                        Text("Edited ${relativeTime(p.modifiedAt)}", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
                    }
                    Box { IconBtn(Ic.Sliders, "Project options for ${p.name}") { menuFor = p }
                        DropdownMenu(menuFor?.id == p.id, { menuFor = null }) {
                            if (!p.corrupted) { DropdownMenuItem({ Text("Open") }, { menuFor = null; onOpen(p.id) }); DropdownMenuItem({ Text("Rename") }, { renameFor = p; menuFor = null })
                                DropdownMenuItem({ Text("Duplicate") }, { menuFor = null; scope.launch { withContext(Dispatchers.IO) { c.store.duplicate(p.id) }; reload() } }) }
                            DropdownMenuItem({ Text("Delete", color = Cf.Danger) }, { deleteFor = p; menuFor = null })
                        } }
                }
            }
        }
    }
    renameFor?.let { p -> RenameDialog(p.name, { renameFor = null }) { n -> renameFor = null; scope.launch { withContext(Dispatchers.IO) { c.store.rename(p.id, n) }; reload() } } }
    deleteFor?.let { p -> AlertDialog({ deleteFor = null }, title = { Text("Delete \"${p.name}\"?") },
        text = { Text("This removes the project and any recordings or copies stored inside it. Your original videos and photos are not touched.") },
        confirmButton = { TextButton({ val id = p.id; deleteFor = null; scope.launch { withContext(Dispatchers.IO) { c.store.delete(id) }; reload() } }) { Text("Delete", color = Cf.Danger) } },
        dismissButton = { TextButton({ deleteFor = null }) { Text("Cancel") } }) }
}
