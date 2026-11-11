package app.clipforge.feature.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import app.clipforge.app.AppSettings
import app.clipforge.app.ClipForgeApp
import app.clipforge.audio.AudioExtractor
import app.clipforge.audio.VoiceRecorder
import app.clipforge.core.common.newId
import app.clipforge.core.model.*
import app.clipforge.core.storage.ProjectStore
import app.clipforge.core.timeline.*
import app.clipforge.playback.PreviewController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

enum class Panel { NONE, SPEED, TRANSITION, EFFECTS, TEXT, AUDIO, TRANSFORM, ASPECT, TRACKS, ASSETS }

sealed interface LoadState {
    data object Loading : LoadState
    data object Ready : LoadState
    data class Failed(val message: String) : LoadState
}

@UnstableApi
class EditorViewModel(app: Application, val projectId: String) : AndroidViewModel(app) {
    private val c = (app as ClipForgeApp).container
    private val store: ProjectStore = c.store
    private val history = EditHistory()
    val preview = PreviewController(app)
    val thumbnails = c.thumbnails
    val waveforms = c.waveforms

    private val _load = MutableStateFlow<LoadState>(LoadState.Loading)
    val load: StateFlow<LoadState> = _load
    private val _project = MutableStateFlow(Project(id = projectId, name = "", createdAt = 0, modifiedAt = 0))
    val project: StateFlow<Project> = _project
    val selectedClipId = MutableStateFlow<String?>(null)
    val playheadUs = MutableStateFlow(0L)
    val viewport = MutableStateFlow(Viewport())
    val panel = MutableStateFlow(Panel.NONE)
    val fullscreen = MutableStateFlow(false)
    fun setFullscreen(on: Boolean) { preview.pause(); fullscreen.value = on; preview.invalidate(); preview.update(_project.value, settings.value.previewShortSide, playheadUs.value) }
    val busy = MutableStateFlow<String?>(null)
    val canUndo = MutableStateFlow(false)
    val canRedo = MutableStateFlow(false)
    val undoLabel = MutableStateFlow<String?>(null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val missing = MutableStateFlow<List<MediaAsset>>(emptyList())
    val recordingLevel = MutableStateFlow<Float?>(null)     // non-null while recording
    val recordingElapsedUs = MutableStateFlow(0L)
    val settings: StateFlow<AppSettings> = c.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val previewError get() = preview.error
    val isPlaying get() = preview.playing

    private var gestureBase: Project? = null
    private var recorder: VoiceRecorder? = null
    private var recordFile: File? = null
    private var recordStartUs = 0L
    private var autosaveJob: Job? = null
    private var dirty = false

    init {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { store.load(projectId) }
            when (r) {
                is ProjectStore.LoadResult.Ok -> {
                    _project.value = r.project
                    if (r.recoveredFromBackup) msg("Project file was damaged — restored from the last good backup.")
                    _load.value = LoadState.Ready
                    refreshMissing()
                    startPipelines()
                    c.pendingImports.remove(projectId)?.let { addMedia(it) }
                }
                is ProjectStore.LoadResult.Corrupt -> _load.value = LoadState.Failed("This project file is damaged and no backup could be restored (${r.reason}).")
                is ProjectStore.LoadResult.Missing -> _load.value = LoadState.Failed("This project no longer exists.")
            }
        }
    }

    @OptIn(FlowPreview::class)
    private fun startPipelines() {
        // preview rebuild: debounced so rapid edits (drags, sliders) don't thrash the player
        viewModelScope.launch {
            combine(_project, settings.map { it.previewShortSide }.distinctUntilChanged()) { p, q -> p to q }.debounce(350).collect { (p, q) ->
                preview.update(p, q, playheadUs.value)
            }
        }
        // playhead follows the player while playing
        viewModelScope.launch {
            preview.playing.collectLatest { playing ->
                while (playing) {
                    val t = preview.positionUs.coerceAtMost(_project.value.durationUs)
                    playheadUs.value = t
                    followPlayhead(t)
                    delay(33)
                }
            }
        }
    }

    private fun followPlayhead(t: Long) {
        val v = viewport.value
        val w = timelineWidthPx
        if (w <= 0f) return
        val x = v.timeToPx(t)
        if (x > w * 0.85f || x < 0f) viewport.value = v.copy(startUs = (t - v.pxToDuration(w * 0.3f)).coerceAtLeast(0))
    }
    var timelineWidthPx = 0f
    private var fitted = false
    /** First measurement of the timeline: zoom so the whole project (min 10 s) fits the width. */
    fun onTimelineWidth(px: Float) {
        timelineWidthPx = px
        if (!fitted && px > 0f && _load.value == LoadState.Ready) { fitted = true; viewport.value = Viewport.fitting(maxOf(_project.value.durationUs, 10 * US_PER_SEC), px) }
    }

    private fun msg(s: String) { messages.tryEmit(s) }

    // ---------- history / mutation ----------
    private fun commit(label: String, key: String? = null, f: (Project) -> Project) {
        val before = _project.value
        val after = f(before)
        if (after == before) return
        history.record(label, before, after, key)
        _project.value = after
        afterEdit()
    }
    private fun afterEdit() {
        canUndo.value = history.canUndo; canRedo.value = history.canRedo; undoLabel.value = history.undoLabel
        dirty = true; scheduleAutosave()
        // drop selection if the clip is gone
        selectedClipId.value?.let { if (_project.value.clip(it) == null) selectedClipId.value = null }
        refreshMissing()
    }
    fun undo() { history.undo()?.let { _project.value = it; afterEdit() } }
    fun redo() { history.redo()?.let { _project.value = it; afterEdit() } }

    fun beginGesture() { gestureBase = _project.value }
    fun gesture(label: String, f: (Project) -> Project) {
        val base = gestureBase ?: _project.value.also { gestureBase = it }
        val after = f(base)
        _project.value = after
        // coalesced: whole drag is one undo step
        history.record(label, base, after, "g:$label"); afterEdit()
    }
    fun endGesture() { history.breakCoalescing(); gestureBase = null; afterEdit() }

    // ---------- selection / playhead ----------
    fun select(id: String?) { selectedClipId.value = id }
    fun seek(us: Long) { val t = us.coerceIn(0, maxOf(_project.value.durationUs, 0)); playheadUs.value = t; preview.seekToUs(t) }
    fun step(frames: Int) { preview.pause(); seek(playheadUs.value + frames * 33_333L) }
    fun togglePlay() { if (preview.playing.value) preview.pause() else { if (playheadUs.value >= _project.value.durationUs - 50_000) seek(0); preview.update(_project.value, settings.value.previewShortSide, playheadUs.value); preview.play() } }
    fun openPanel(p: Panel) { panel.value = if (panel.value == p) Panel.NONE else p }

    // ---------- clip operations ----------
    private fun targetForSplit(): Clip? {
        val p = _project.value; val t = playheadUs.value
        selectedClipId.value?.let { id -> p.clip(id)?.let { if (it.contains(t)) return it } }
        return p.tracks.filter { it.visible && !it.locked }.reversed().flatMap { it.clips }.firstOrNull { it.contains(t) }
    }
    fun canSplit(): Boolean = targetForSplit()?.let { TimelineOps.canSplit(_project.value, it.id, playheadUs.value) } ?: false
    fun splitAtPlayhead() {
        val c = targetForSplit() ?: return msg("Move the playhead over a clip to split it.")
        if (!TimelineOps.canSplit(_project.value, c.id, playheadUs.value)) return msg("Too close to the clip edge to split here.")
        commit("Split") { TimelineOps.splitClip(it, c.id, playheadUs.value) }
        selectedClipId.value = c.id
    }
    fun deleteSelected() { val id = selectedClipId.value ?: return; commit("Delete clip") { TimelineOps.deleteClip(it, id, settings.value.rippleDelete) }; selectedClipId.value = null }
    fun duplicateSelected() { val id = selectedClipId.value ?: return; commit("Duplicate") { TimelineOps.duplicateClip(it, id) } }
    fun setSpeed(speed: Double) { val id = selectedClipId.value ?: return; commit("Speed", "speed") { TimelineOps.setSpeed(it, id, speed) } }
    fun setKeepPitch(v: Boolean) = updateSelected("Pitch mode") { it.copy(keepPitch = v) }
    fun updateSelected(label: String, key: String? = null, f: (Clip) -> Clip) { val id = selectedClipId.value ?: return; commit(label, key) { TimelineOps.updateClip(it, id, f) } }
    fun setTransition(tr: Transition?) {
        val id = selectedClipId.value ?: return
        val type = tr?.type ?: TransitionType.CUT
        TimelineOps.transitionBlocker(_project.value, id, type)?.let { msg(it); return }
        commit("Transition") { TimelineOps.setTransition(it, id, tr) }
    }
    fun clearFadeToBlack() { val id = selectedClipId.value ?: return; commit("Remove fade") { TimelineOps.clearFadeToBlack(it, id) } }

    // timeline gestures
    fun moveClipGesture(id: String, newStartUs: Long, toTrack: String?) = gesture("Move clip") { TimelineOps.moveClip(it, id, newStartUs, toTrack) }
    fun trimStartGesture(id: String, newStartUs: Long) = gesture("Trim start") { TimelineOps.trimStart(it, id, newStartUs) }
    fun trimEndGesture(id: String, newEndUs: Long) = gesture("Trim end") { TimelineOps.trimEnd(it, id, newEndUs) }
    fun reorderSelected(delta: Int) {
        val id = selectedClipId.value ?: return; val t = _project.value.trackOf(id) ?: return
        val i = t.sortedClips.indexOfFirst { it.id == id }
        commit("Reorder") { TimelineOps.reorder(it, id, i + delta) }
    }

    // ---------- tracks ----------
    fun addTrack(kind: TrackKind) = commit("Add track") { TimelineOps.addTrack(it, kind) }
    fun toggleTrackVisible(id: String) = commit("Track visibility") { p -> p.track(id)?.let { TimelineOps.setTrackVisible(p, id, !it.visible) } ?: p }
    fun toggleTrackLock(id: String) = commit("Track lock") { p -> p.track(id)?.let { TimelineOps.setTrackLocked(p, id, !it.locked) } ?: p }
    fun removeTrack(id: String) = commit("Remove track") { TimelineOps.removeEmptyTrack(it, id) }
    fun setAspect(a: AspectRatio) = commit("Aspect ratio") { it.copy(aspect = a) }
    fun setExport(s: ExportSettings) = commit("Export settings") { it.copy(export = s) }
    fun rename(name: String) = commit("Rename") { it.copy(name = name.trim().ifBlank { it.name }) }

    // ---------- media ----------
    fun addMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            busy.value = "Importing ${uris.size} file${if (uris.size > 1) "s" else ""}…"
            val results = c.importer.import(projectId, uris)
            busy.value = null
            val good = results.mapNotNull { it.asset }
            results.forEach { r -> r.error?.let { msg(it) }; r.warnings.forEach { w -> msg("${r.source}: $w") } }
            if (good.isEmpty()) return@launch
            commit(if (good.size > 1) "Add media" else "Add ${good[0].kind.name.lowercase()}") { p0 ->
                var p = p0.copy(assets = p0.assets + good)
                var audioCursor = playheadUs.value
                for (a in good) {
                    when (a.kind) {
                        MediaKind.VIDEO, MediaKind.IMAGE -> {
                            val track = p.tracks.firstOrNull { it.kind == TrackKind.VIDEO && it.visible && !it.locked } ?: return@commit p
                            val dur = if (a.kind == MediaKind.IMAGE) DEFAULT_IMAGE_US else a.durationUs
                            val type = if (a.kind == MediaKind.IMAGE) ClipType.IMAGE else ClipType.VIDEO
                            p = TimelineOps.addClip(p, track.id, Clip(newId("c"), type, a.id, 0, 0, dur, label = a.displayName))
                        }
                        MediaKind.AUDIO -> {
                            val track = p.tracks.firstOrNull { it.kind == TrackKind.AUDIO && !it.locked } ?: return@commit p
                            p = TimelineOps.addClip(p, track.id, Clip(newId("c"), ClipType.AUDIO, a.id, 0, 0, a.durationUs, label = a.displayName), audioCursor)
                        }
                    }
                }
                p
            }
            // select the first newly added clip
            _project.value.tracks.flatMap { it.clips }.lastOrNull { it.assetId == good.first().id }?.let { selectedClipId.value = it.id }
            if (_project.value.tracks.flatMap { it.clips }.any { it.assetId == good.first().id }) viewport.value = Viewport.fitting(maxOf(_project.value.durationUs, 10 * US_PER_SEC), timelineWidthPx.coerceAtLeast(700f))
        }
    }

    fun addSticker(uri: Uri) = viewModelScope.launch {
        val r = c.importer.import(projectId, listOf(uri)).first()
        val a = r.asset
        if (a == null || a.kind != MediaKind.IMAGE) { msg(r.error ?: "Stickers must be images (JPEG, PNG or WebP)."); return@launch }
        commit("Add sticker") { p0 ->
            val p = p0.copy(assets = p0.assets + a)
            val track = p.tracks.firstOrNull { it.kind == TrackKind.TEXT && !it.locked } ?: return@commit p
            TimelineOps.addClip(p, track.id, Clip(newId("c"), ClipType.STICKER, a.id, 0, 0, DEFAULT_TEXT_US, transform = Transform(scale = 0.35f), label = a.displayName), playheadUs.value)
        }
        _project.value.tracks.flatMap { it.clips }.lastOrNull { it.type == ClipType.STICKER }?.let { selectedClipId.value = it.id }
    }

    fun addText() {
        commit("Add text") { p ->
            val track = p.tracks.firstOrNull { it.kind == TrackKind.TEXT && !it.locked } ?: return@commit p
            TimelineOps.addClip(p, track.id, Clip(newId("c"), ClipType.TEXT, null, 0, 0, DEFAULT_TEXT_US, text = TextLayer("Your text"), label = "Text"), playheadUs.value)
        }
        _project.value.tracks.flatMap { it.clips }.lastOrNull { it.type == ClipType.TEXT }?.let { selectedClipId.value = it.id; panel.value = Panel.TEXT }
    }

    fun extractAudio() {
        val clip = selectedClipId.value?.let { _project.value.clip(it) } ?: return
        val asset = _project.value.asset(clip.assetId)
        if (clip.type != ClipType.VIDEO || asset == null || !asset.hasAudio) return msg("Select a video clip that has audio.")
        viewModelScope.launch {
            busy.value = "Extracting audio…"
            val out = File(store.mediaDir(projectId), "audio_${System.currentTimeMillis()}.m4a")
            val err = withContext(Dispatchers.IO) { AudioExtractor.extract(getApplication(), Uri.parse(asset.uri), out) }
            if (err != null) { busy.value = null; return@launch msg(err) }
            val pr = withContext(Dispatchers.IO) { c.probe.probe(Uri.fromFile(out), "Audio of ${asset.displayName}", true) }
            busy.value = null
            val a = (pr as? app.clipforge.media.ProbeResult.Ok)?.asset ?: return@launch msg("Extracted audio couldn't be read back.")
            commit("Extract audio") { p0 ->
                val p = p0.copy(assets = p0.assets + a)
                val track = p.tracks.firstOrNull { it.kind == TrackKind.AUDIO && !it.locked } ?: return@commit p
                val end = minOf(a.durationUs, clip.sourceOutUs)
                TimelineOps.addClip(p, track.id, Clip(newId("c"), ClipType.AUDIO, a.id, clip.startUs, clip.sourceInUs.coerceAtMost(a.durationUs - MIN_CLIP_US), end, speed = clip.speed, label = a.displayName), clip.startUs)
            }
            msg("Audio extracted to a new audio clip. Mute the video clip to avoid doubling it.")
        }
    }

    // ---------- voice-over ----------
    fun startRecording(): Boolean {
        if (recorder?.isRecording == true) return true
        val r = c.newRecorder(); val f = File(store.mediaDir(projectId), "voice_${System.currentTimeMillis()}.wav")
        if (!r.start(f)) { msg("Couldn't start the microphone."); return false }
        recorder = r; recordFile = f; recordStartUs = playheadUs.value
        // monitor the preview while recording so the narrator can follow the video
        preview.update(_project.value, settings.value.previewShortSide, playheadUs.value); preview.play()
        recordingLevel.value = 0f
        viewModelScope.launch { while (recorder?.isRecording == true) { recordingLevel.value = recorder?.level ?: 0f; recordingElapsedUs.value = recorder?.elapsedUs ?: 0L; delay(60) } }
        return true
    }
    fun stopRecording() {
        val r = recorder ?: return; preview.pause()
        val f = r.stop(); recorder = null; recordingLevel.value = null
        if (f == null) return msg("Nothing was recorded.")
        viewModelScope.launch {
            val pr = withContext(Dispatchers.IO) { c.probe.probe(Uri.fromFile(f), "Voice-over", true) }
            val a = (pr as? app.clipforge.media.ProbeResult.Ok)?.asset ?: return@launch msg("Recording couldn't be read back.")
            commit("Voice-over") { p0 ->
                val p = p0.copy(assets = p0.assets + a)
                val track = p.tracks.filter { it.kind == TrackKind.AUDIO && !it.locked }.let { ts -> ts.firstOrNull { t -> t.clips.none { it.startUs < recordStartUs + a.durationUs && it.endUs > recordStartUs } } } ?: TimelineOps.addTrack(p, TrackKind.AUDIO).let { return@commit TimelineOps.addClip(it, it.tracks.last().id, Clip(newId("c"), ClipType.AUDIO, a.id, 0, 0, a.durationUs, label = "Voice-over"), recordStartUs) }
                TimelineOps.addClip(p, track.id, Clip(newId("c"), ClipType.AUDIO, a.id, 0, 0, a.durationUs, label = "Voice-over"), recordStartUs)
            }
        }
    }

    // ---------- missing media ----------
    private fun refreshMissing() {
        viewModelScope.launch(Dispatchers.IO) {
            val used = _project.value.tracks.flatMap { it.clips }.mapNotNull { it.assetId }.toSet()
            val m = _project.value.assets.filter { it.id in used && !c.importer.isAvailable(it) }
            missing.value = m
        }
    }
    fun relink(old: MediaAsset, uri: Uri) = viewModelScope.launch {
        busy.value = "Relinking…"
        val (n, err) = c.importer.relink(projectId, old, uri)
        busy.value = null
        if (n == null) return@launch msg(err ?: "Couldn't relink.")
        commit("Relink media") { p -> p.copy(assets = p.assets.map { if (it.id == old.id) n else it }) }
        msg("Relinked ${old.displayName}.")
    }

    /** The export screen saves chosen export settings to the manifest; pick them up when returning without touching undo history. */
    fun syncExportFromDisk() {
        viewModelScope.launch {
            val disk = withContext(Dispatchers.IO) { (store.load(projectId) as? ProjectStore.LoadResult.Ok)?.project } ?: return@launch
            if (disk.export != _project.value.export) _project.value = _project.value.copy(export = disk.export)
        }
    }

    // ---------- persistence ----------
    private fun scheduleAutosave() { autosaveJob?.cancel(); autosaveJob = viewModelScope.launch { delay(800); saveNow() } }
    suspend fun saveNow() {
        if (_load.value != LoadState.Ready || !dirty) return
        val p = _project.value.copy(modifiedAt = System.currentTimeMillis()); dirty = false
        withContext(Dispatchers.IO + NonCancellable) { store.save(p) }
    }
    fun flush() { viewModelScope.launch(NonCancellable) { saveNow() } }

    override fun onCleared() {
        recorder?.stop(); preview.release()
        if (dirty && _load.value == LoadState.Ready) runBlocking { saveNow() }
        super.onCleared()
    }
}
