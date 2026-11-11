package app.clipforge.feature.export

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.common.formatTime
import app.clipforge.core.design.*
import app.clipforge.core.model.*
import app.clipforge.core.storage.ProjectStore
import app.clipforge.core.timeline.ExportValidator
import app.clipforge.core.timeline.OutputSize
import app.clipforge.export.DeviceCaps
import app.clipforge.export.ExportState
import app.clipforge.render.RenderPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ExportScreen(projectId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current; val c = (ctx.applicationContext as ClipForgeApp).container
    val scope = rememberCoroutineScope()
    var project by remember { mutableStateOf<Project?>(null) }
    var s by remember { mutableStateOf(ExportSettings()) }
    val state by c.exportManager.state.collectAsStateWithLifecycle()
    LaunchedEffect(projectId) {
        val p = withContext(Dispatchers.IO) { (c.store.load(projectId) as? ProjectStore.LoadResult.Ok)?.project }
        project = p; if (p != null) s = p.export
        if (c.exportManager.state.value is ExportState.Done || c.exportManager.state.value is ExportState.Failed) c.exportManager.dismiss()
    }
    val p = project
    Column(Modifier.fillMaxSize().background(Cf.Bg).verticalScroll(rememberScrollState())) {
        CfTopBar("Export", onBack = { if (!c.exportManager.isRunning) onBack() else onBack() })
        if (p == null) { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }; return@Column }

        // capability + validation (recomputed when settings change)
        val caps = remember(s.codec) { DeviceCaps.caps(s.codec) }
        val enc = remember(s.codec) { DeviceCaps.encoder(s.codec) }
        val check = ExportValidator.validate(s, p.aspect, caps)
        val size = OutputSize.of(p.aspect, s.shortSide)
        val plan = remember(p, s.shortSide) { RenderPlanner.plan(p, size) }
        fun persist(n: ExportSettings) { s = n; scope.launch(Dispatchers.IO) { c.store.save(p.copy(export = n)) } }

        when (val st = state) {
            is ExportState.Running -> RunningCard(st.projectName, st.progress, onCancel = { c.exportManager.cancel() })
            is ExportState.Done -> DoneCard(st, ctx, onDone = { c.exportManager.dismiss(); onBack() })
            else -> {
                if (st is ExportState.Failed) CfCard(Modifier.padding(16.dp).fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) { CfIcon(Ic.Warning, Cf.Danger); Text("  Export failed", style = MaterialTheme.typography.titleMedium) }; Text(st.message, style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(top = 6.dp).semantics { contentDescription = "Export error" }) }
                CfCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Text("${formatTime(p.durationUs)} · ${p.aspect.label} · ${size.width}×${size.height}", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
                }
                SectionLabel("Resolution  (✕ = beyond this device's encoder)")
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportValidator.RESOLUTIONS.forEach { r ->
                        // "supported" = within the encoder's reported limits (alignment quirks such as 1080 not being 16-aligned are handled by Media3)
                        val ok = ExportValidator.validate(s.copy(shortSide = r), p.aspect, caps).issues.none { "too large" in it }
                        Pill(when (r) { 720 -> "720p"; 1080 -> "1080p"; 1440 -> "1440p"; else -> "4K" } + if (!ok) " ✕" else "", s.shortSide == r) { persist(s.copy(shortSide = r, videoBitrateKbps = ExportValidator.suggestedBitrateKbps(r, s.fps, s.codec))) }
                    }
                }
                SectionLabel("Frame rate")
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { ExportValidator.FPS.forEach { f -> Pill("$f fps" + if (f > caps.maxFps) " ✕" else "", s.fps == f) { persist(s.copy(fps = f, videoBitrateKbps = ExportValidator.suggestedBitrateKbps(s.shortSide, f, s.codec))) } } }
                SectionLabel("Video codec")
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { VideoCodec.values().forEach { k -> val has = k == VideoCodec.H264 || caps.hevc; Pill(k.label + if (!has) " ✕" else "", s.codec == k) { persist(s.copy(codec = k, videoBitrateKbps = ExportValidator.suggestedBitrateKbps(s.shortSide, s.fps, k))) } } }
                LabeledSlider("Video bitrate", s.videoBitrateKbps / 1000f, 1f..60f, "${"%.1f".format(s.videoBitrateKbps / 1000f)} Mbps", { persist(s.copy(videoBitrateKbps = (it * 10).roundToInt() * 100)) })
                Row(Modifier.padding(horizontal = 16.dp)) { GhostButton("Recommended bitrate") { persist(s.copy(videoBitrateKbps = ExportValidator.suggestedBitrateKbps(s.shortSide, s.fps, s.codec))) } }
                CfCard(Modifier.padding(16.dp).fillMaxWidth()) {
                    Text("Estimated size  ≈ ${"%.1f".format(ExportValidator.estimatedSizeBytes(p.durationUs, s) / 1_048_576.0)} MB", style = MaterialTheme.typography.titleMedium)
                    Text("Container MP4 · AAC ${s.audioBitrateKbps} kbps · saved to Movies/ClipForge", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
                    Text(enc?.let { "Encoder: ${it.name} (${if (it.hardware) "hardware" else "software"}), up to ${it.caps.maxWidth}×${it.caps.maxHeight}" } ?: "No ${s.codec.label} encoder found on this device", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
                }
                if (!check.ok) CfCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) { CfIcon(Ic.Warning, Cf.Warn); Text("  This device can't do these settings", style = MaterialTheme.typography.titleMedium) }
                    check.issues.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(top = 4.dp)) }
                    check.suggested?.let { sg -> Spacer(Modifier.height(8.dp)); GhostButton("Use ${sg.shortSide}p · ${sg.fps} fps · ${sg.codec.label}") { persist(sg) } }
                }
                plan.warnings.forEach { w -> Text("⚠ $w", style = MaterialTheme.typography.bodySmall, color = Cf.Warn, modifier = Modifier.padding(16.dp, 4.dp)) }
                Spacer(Modifier.height(8.dp))
                GradientButton("Export MP4", enabled = check.ok && !plan.isEmpty, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    persist(s); c.exportManager.start(p.copy(export = s), s)
                }
                Text("Export runs in the background with a notification; you can leave the app. No ads, no upload — the file stays on your phone.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp))
            }
        }
    }
}

@Composable
private fun RunningCard(name: String, progress: Float, onCancel: () -> Unit) {
    CfCard(Modifier.padding(16.dp).fillMaxWidth()) {
        Text("Exporting $name", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().semantics { contentDescription = "Export progress ${(progress * 100).toInt()} percent" }, color = Cf.Accent, trackColor = Cf.Line)
        Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(12.dp)); GhostButton("Cancel export", onClick = onCancel)
    }
}

@Composable
private fun DoneCard(st: ExportState.Done, ctx: android.content.Context, onDone: () -> Unit) {
    val o = st.outcome
    CfCard(Modifier.padding(16.dp).fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) { CfIcon(Ic.Check, Cf.Ok, 24.dp); Text("  Export complete", style = MaterialTheme.typography.titleMedium) }
        Text("${o.width}×${o.height} · ${formatTime(o.durationUs)} · ${"%.1f".format(o.sizeBytes / 1_048_576.0)} MB${if (!o.hasAudio) " · no audio" else ""}", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(top = 6.dp))
        Text("Saved to Movies/ClipForge" + (o.encoderUsed?.let { " · encoder $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
        st.outcome.warnings.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = Cf.Warn) }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GradientButton("Play", modifier = Modifier.weight(1f)) { st.savedUri?.let { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(it, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            GhostButton("Share", modifier = Modifier.weight(1f)) {
                st.savedUri?.let { u -> ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        Spacer(Modifier.height(8.dp)); GhostButton("Done", Modifier.fillMaxWidth(), onClick = onDone)
    }
}
