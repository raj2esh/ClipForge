package app.clipforge.feature.editor

import android.Manifest
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import app.clipforge.core.common.formatTime
import app.clipforge.core.design.*
import app.clipforge.core.model.*
import app.clipforge.core.timeline.TimelineOps
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(projectId: String, onBack: () -> Unit, onExport: () -> Unit) {
    val app = LocalContext.current.applicationContext as android.app.Application
    val vm: EditorViewModel = viewModel(key = "editor-$projectId", factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = EditorViewModel(app, projectId) as T
    })
    val load by vm.load.collectAsStateWithLifecycle()
    when (val l = load) {
        LoadState.Loading -> Box(Modifier.fillMaxSize().background(Cf.Bg), Alignment.Center) { CircularProgressIndicator() }
        is LoadState.Failed -> Column(Modifier.fillMaxSize().background(Cf.Bg).statusBarsPadding()) {
            CfTopBar("Project", onBack)
            EmptyState("Can't open this project", l.message) { GhostButton("Back to projects", onClick = onBack) }
        }
        LoadState.Ready -> EditorContent(vm, onBack, onExport)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorContent(vm: EditorViewModel, onBack: () -> Unit, onExport: () -> Unit) {
    val project by vm.project.collectAsStateWithLifecycle()
    val selectedId by vm.selectedClipId.collectAsStateWithLifecycle()
    val playhead by vm.playheadUs.collectAsStateWithLifecycle()
    val viewport by vm.viewport.collectAsStateWithLifecycle()
    val panel by vm.panel.collectAsStateWithLifecycle()
    val fullscreen by vm.fullscreen.collectAsStateWithLifecycle()
    val playing by vm.isPlaying.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val canUndo by vm.canUndo.collectAsStateWithLifecycle(); val canRedo by vm.canRedo.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val recLevel by vm.recordingLevel.collectAsStateWithLifecycle(); val recElapsed by vm.recordingElapsedUs.collectAsStateWithLifecycle()
    val previewError by vm.previewError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var relinkTarget by remember { mutableStateOf<MediaAsset?>(null) }
    val selected = selectedId?.let { project.clip(it) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.preview.pause(); vm.flush() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.syncExportFromDisk() }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addMedia(it) }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.addMedia(it) }
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::addSticker) }
    val pickRelink = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> val t = relinkTarget; if (uri != null && t != null) vm.relink(t, uri); relinkTarget = null }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.startRecording() else scope.launch { snackbar.showSnackbar("Microphone permission is needed to record a voice-over.") } }
    val ctx = LocalContext.current
    fun toggleRecord() {
        if (recLevel != null) vm.stopRecording()
        else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) vm.startRecording()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    BackHandler(enabled = fullscreen || panel != Panel.NONE) { if (fullscreen) vm.setFullscreen(false) else vm.panel.value = Panel.NONE }

    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PreviewPane(vm, project, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp)).background(Color(0xAA000000)), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(if (playing) Ic.Pause else Ic.Play, if (playing) "Pause" else "Play") { vm.togglePlay() }
                Text("${formatTime(playhead)} / ${formatTime(project.durationUs)}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp))
                IconBtn(Ic.Close, "Exit full screen") { vm.setFullscreen(false) }
            }
        }
        return
    }

    Scaffold(containerColor = Cf.Bg, snackbarHost = { SnackbarHost(snackbar) }, contentWindowInsets = WindowInsets(0)) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).background(Cf.Bg).navigationBarsPadding()) {
            CfTopBar(project.name, onBack = { vm.flush(); onBack() }) {
                IconBtn(Ic.Undo, "Undo", canUndo) { vm.undo() }
                IconBtn(Ic.Redo, "Redo", canRedo) { vm.redo() }
                IconBtn(Ic.Edit, "Rename project") { renaming = true }
                GradientButton("Export", enabled = !project.isEmpty, modifier = Modifier.height(36.dp).padding(end = 8.dp)) { vm.preview.pause(); vm.flush(); onExport() }
            }
            if (missing.isNotEmpty()) Row(Modifier.fillMaxWidth().background(Cf.Danger.copy(alpha = 0.18f)).clickable { vm.panel.value = Panel.ASSETS }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CfIcon(Ic.Warning, Cf.Danger, 18.dp); Text("  ${missing.size} media file${if (missing.size > 1) "s" else ""} missing — tap to relink", style = MaterialTheme.typography.bodySmall)
            }
            // ---- preview
            Box(Modifier.weight(1f).fillMaxWidth().heightIn(min = 120.dp).background(Color.Black), contentAlignment = Alignment.Center) {
                if (project.isEmpty) Text("Tap + to add a video, photo or music", color = Cf.Muted)
                else PreviewPane(vm, project, Modifier.fillMaxSize())
                previewError?.let { Text(it, color = Cf.Warn, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.BottomCenter).background(Color(0xCC000000)).padding(8.dp)) }
                busy?.let { Row(Modifier.align(Alignment.Center).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(Color(0xDD000000)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("  $it") } }
            }
            // ---- transport
            Row(Modifier.fillMaxWidth().background(Cf.Panel).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${formatTime(playhead, true)} / ${formatTime(project.durationUs)}", style = MaterialTheme.typography.labelMedium, color = Cf.Muted, modifier = Modifier.weight(1f).padding(start = 8.dp))
                IconBtn(Ic.StepBack, "Previous frame") { vm.step(-1) }
                IconBtn(if (playing) Ic.Pause else Ic.Play, if (playing) "Pause" else "Play", enabled = !project.isEmpty, tint = Cf.Accent, size = 26) { vm.togglePlay() }
                IconBtn(Ic.StepForward, "Next frame") { vm.step(1) }
                IconBtn(Ic.Fullscreen, "Full screen preview", enabled = !project.isEmpty) { vm.setFullscreen(true) }
            }
            // ---- timeline
            val cb = remember(vm) {
                TimelineCallbacks(onSelect = vm::select, onSeek = { vm.preview.pause(); vm.seek(it) }, onViewport = { vm.viewport.value = it },
                    onGestureBegin = vm::beginGesture, onGestureEnd = vm::endGesture,
                    onMove = vm::moveClipGesture, onTrimStart = vm::trimStartGesture, onTrimEnd = vm::trimEndGesture)
            }
            TimelineView(project, selectedId, playhead, viewport, cb, vm.thumbnails, vm.waveforms, settings.snapping, settings.thumbnails, settings.haptics) { vm.onTimelineWidth(it) }
            HorizontalDivider(color = Cf.Line)
            // ---- toolbar / panel
            AnimatedContent(panel, transitionSpec = { (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { it / 3 } + fadeOut()) }, label = "panel") { p ->
                when (p) {
                    Panel.NONE -> Toolbar(vm, project, selected, canSplit = vm.canSplit(), onAdd = { showAdd = true })
                    Panel.SPEED -> PanelShell("Speed", { vm.panel.value = Panel.NONE }) { if (selected != null && selected.isTimeStretchable) SpeedPanel(selected, vm) else NeedClip("a video or audio clip") }
                    Panel.TRANSITION -> PanelShell("Transitions", { vm.panel.value = Panel.NONE }) { if (selected != null && project.trackOf(selected.id)?.kind == TrackKind.VIDEO) TransitionPanel(selected, vm, project) else NeedClip("a clip on a video track") }
                    Panel.EFFECTS -> PanelShell("Effects & colour", { vm.panel.value = Panel.NONE }) { if (selected != null && (selected.type == ClipType.VIDEO || selected.type == ClipType.IMAGE)) EffectsPanel(selected, vm) else NeedClip("a video or photo clip") }
                    Panel.TEXT -> PanelShell("Text", { vm.panel.value = Panel.NONE }) { if (selected != null && selected.type == ClipType.TEXT) TextPanel(selected, vm) else { NeedClip("a text clip"); Box(Modifier.padding(16.dp)) { GhostButton("Add text at playhead") { vm.addText() } } } }
                    Panel.AUDIO -> PanelShell("Audio", { vm.panel.value = Panel.NONE }) { AudioPanel(selected, vm, ::toggleRecord, recLevel, recElapsed, project) }
                    Panel.TRANSFORM -> PanelShell("Transform", { vm.panel.value = Panel.NONE }) { if (selected != null && selected.type != ClipType.AUDIO) TransformPanel(selected, vm) else NeedClip("a video, photo, text or sticker clip") }
                    Panel.ASPECT -> PanelShell("Aspect ratio", { vm.panel.value = Panel.NONE }) { AspectPanel(project, vm) }
                    Panel.TRACKS -> PanelShell("Tracks", { vm.panel.value = Panel.NONE }) { TracksPanel(project, vm) }
                    Panel.ASSETS -> PanelShell("Project media", { vm.panel.value = Panel.NONE }) { AssetsPanel(project, missing.map { it.id }.toSet()) { a -> relinkTarget = a; pickRelink.launch(arrayOf("*/*")) } }
                }
            }
        }
    }

    if (showAdd) ModalBottomSheet(onDismissRequest = { showAdd = false }, containerColor = Cf.Panel) {
        Column(Modifier.padding(bottom = 24.dp)) {
            SheetItem(Ic.Film, "Video or photo", "MP4, MOV, MKV, JPEG, PNG, WebP…") { showAdd = false; pickMedia.launch(arrayOf("video/*", "image/*")) }
            SheetItem(Ic.Music, "Music or audio", "MP3, WAV, AAC/M4A…") { showAdd = false; pickAudio.launch(arrayOf("audio/*")) }
            SheetItem(Ic.Mic, "Record voice-over", "Starts at the playhead") { showAdd = false; vm.openPanel(Panel.AUDIO); toggleRecord() }
            SheetItem(Ic.Text, "Text", "Add a title or caption") { showAdd = false; vm.addText() }
            SheetItem(Ic.Image, "Sticker / overlay image", "A PNG or WebP on top of the video") { showAdd = false; pickSticker.launch(arrayOf("image/*")) }
        }
    }
    if (renaming) RenameDialog(project.name, { renaming = false }) { vm.rename(it); renaming = false }
}

@Composable private fun NeedClip(what: String) = Text("Select $what on the timeline first.", color = Cf.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))

@Composable
private fun SheetItem(ic: Ic, title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        CfIcon(ic, Cf.Accent, 24.dp); Column(Modifier.padding(start = 16.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, style = MaterialTheme.typography.bodySmall, color = Cf.Muted) }
    }
}

@Composable
fun RenameDialog(current: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(current) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Rename project") },
        text = { OutlinedTextField(v, { v = it.take(60) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onOk(v) }, enabled = v.isNotBlank()) { Text("Rename") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun Toolbar(vm: EditorViewModel, project: Project, selected: Clip?, canSplit: Boolean, onAdd: () -> Unit) {
    val hasSel = selected != null
    val kind = selected?.let { project.trackOf(it.id)?.kind }
    Row(Modifier.fillMaxWidth().background(Cf.Panel).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ToolBtn(Ic.Plus, "Add", onClick = onAdd)
        ToolBtn(Ic.Split, "Split", enabled = canSplit) { vm.splitAtPlayhead() }
        ToolBtn(Ic.Trash, "Delete", enabled = hasSel) { vm.deleteSelected() }
        ToolBtn(Ic.Copy, "Duplicate", enabled = hasSel) { vm.duplicateSelected() }
        ToolBtn(Ic.Speed, "Speed", enabled = selected?.isTimeStretchable == true) { vm.openPanel(Panel.SPEED) }
        ToolBtn(Ic.Transition, "Transition", enabled = kind == TrackKind.VIDEO) { vm.openPanel(Panel.TRANSITION) }
        ToolBtn(Ic.Sparkle, "Effects", enabled = selected?.type == ClipType.VIDEO || selected?.type == ClipType.IMAGE) { vm.openPanel(Panel.EFFECTS) }
        ToolBtn(Ic.Transform, "Transform", enabled = hasSel && selected?.type != ClipType.AUDIO) { vm.openPanel(Panel.TRANSFORM) }
        ToolBtn(Ic.Text, "Text") { if (selected?.type == ClipType.TEXT) vm.openPanel(Panel.TEXT) else vm.addText() }
        ToolBtn(Ic.Volume, "Audio") { vm.openPanel(Panel.AUDIO) }
        ToolBtn(Ic.Aspect, "Ratio ${project.aspect.label}") { vm.openPanel(Panel.ASPECT) }
        ToolBtn(Ic.Layers, "Tracks") { vm.openPanel(Panel.TRACKS) }
        ToolBtn(Ic.Folder, "Media") { vm.openPanel(Panel.ASSETS) }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PreviewPane(vm: EditorViewModel, project: Project, modifier: Modifier) {
    val player by vm.preview.playerFlow.collectAsStateWithLifecycle()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = project.aspect.ratio.toFloat()
        val w = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
        val h = if (maxWidth / maxHeight > ratio) maxHeight else maxWidth / ratio
        AndroidView(modifier = Modifier.size(w, h).semantics { contentDescription = "Video preview" }, factory = { ctx ->
            PlayerView(ctx).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK); setKeepContentOnPlayerReset(true); this.player = player }
        }, update = { if (it.player !== player) it.player = player }, onRelease = { it.player = null })
    }
}
