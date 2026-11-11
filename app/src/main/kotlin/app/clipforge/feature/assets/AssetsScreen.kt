package app.clipforge.feature.assets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.common.formatTime
import app.clipforge.core.design.*
import app.clipforge.core.model.MediaAsset
import app.clipforge.core.model.MediaKind
import app.clipforge.core.storage.ProjectStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Row(val projectId: String, val projectName: String, val asset: MediaAsset, val ok: Boolean)

/** Library of every media file referenced by any project, with availability. Missing files are fixed inside the project (Relink). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun AssetsScreen(onOpenProject: (String) -> Unit) {
    val c = (LocalContext.current.applicationContext as ClipForgeApp).container
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<Row>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        scope.launch {
            rows = withContext(Dispatchers.IO) {
                c.store.list().filter { !it.corrupted }.flatMap { s -> (c.store.load(s.id) as? ProjectStore.LoadResult.Ok)?.project?.let { p -> p.assets.map { Row(p.id, p.name, it, c.importer.isAvailable(it)) } } ?: emptyList() }
            }; loaded = true
        }
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxSize().background(Cf.Bg)) {
        CfTopBar("Assets")
        val missing = rows.count { !it.ok }
        if (missing > 0) Text("$missing file${if (missing > 1) "s are" else " is"} missing. Open the project and use Media → Relink.", color = Cf.Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (loaded && rows.isEmpty()) EmptyState("No media yet", "Imported videos, photos and audio from all your projects appear here.")
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(rows, key = { it.projectId + it.asset.id }) { r ->
                Row(Modifier.fillMaxWidth().clickable { onOpenProject(r.projectId) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CfIcon(when (r.asset.kind) { MediaKind.VIDEO -> Ic.Film; MediaKind.IMAGE -> Ic.Image; MediaKind.AUDIO -> Ic.Music }, if (r.ok) Cf.Accent else Cf.Danger)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(r.asset.displayName, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                        Text("${r.projectName} · " + (if (r.asset.durationUs > 0) formatTime(r.asset.durationUs) + " · " else "") + (if (r.asset.width > 0) "${r.asset.displayWidth}×${r.asset.displayHeight}" else r.asset.kind.name.lowercase()), style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
                    }
                    if (!r.ok) Text("Missing", color = Cf.Danger, style = MaterialTheme.typography.labelMedium)
                }
                HorizontalDivider(color = Cf.Line)
            }
        }
    }
}
