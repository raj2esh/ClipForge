package app.clipforge.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.clipforge.core.design.*
import app.clipforge.core.model.*
import app.clipforge.core.timeline.ExportValidator
import app.clipforge.core.timeline.TimelineOps
import app.clipforge.render.Fonts
import kotlin.math.roundToInt

private fun fmt(v: Float, d: Int = 2) = "%.${d}f".format(v)
private val colorChoices = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFF5A5F, 0xFFF59E0B, 0xFFFFE066, 0xFF34D399, 0xFF4F9DFF, 0xFF8B5CF6, 0xFFEC4899).map { it.toInt() }

@Composable
private fun Swatches(selected: Int, none: Boolean = false, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (none) Box(Modifier.size(30.dp).clip(CircleShape).border(2.dp, if (selected == 0) Cf.Accent else Cf.Line, CircleShape).clickable { onPick(0) }.semantics { contentDescription = "None" }, contentAlignment = Alignment.Center) { Text("∅", color = Cf.Muted) }
        colorChoices.forEach { c -> Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c)).border(2.dp, if (selected == c) Cf.Accent else Cf.Line, CircleShape).clickable { onPick(c) }.semantics { contentDescription = "Colour" }) }
    }
}

@Composable
private fun PillRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
fun PanelShell(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Cf.Panel).heightIn(max = 330.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconBtn(Ic.Check, "Done", tint = Cf.Accent, onClick = onClose)
        }
        HorizontalDivider(color = Cf.Line)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp), content = content)
    }
}

// ---------------- speed ----------------
@Composable
fun SpeedPanel(clip: Clip, vm: EditorViewModel) {
    SectionLabel("Playback speed")
    PillRow { TimelineOps.SPEED_PRESETS.forEach { s -> Pill("${if (s == s.toInt().toDouble()) s.toInt().toString() else s.toString()}x", kotlin.math.abs(clip.speed - s) < 0.001) { vm.setSpeed(s) } } }
    LabeledSlider("Custom speed", clip.speed.toFloat().coerceIn(0.1f, 8f), 0.1f..4f, "${fmt(clip.speed.toFloat())}x", { vm.setSpeed(((it * 20).roundToInt() / 20.0).coerceAtLeast(0.1)) })
    Text("Slow motion < 1x, fast motion > 1x. Allowed range 0.1x–8x. Later clips on the track shift to stay in order.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp))
    if (clip.type == ClipType.VIDEO || clip.type == ClipType.AUDIO) {
        SectionLabel("Audio at this speed")
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (clip.keepPitch) "Keep pitch (time-stretch)" else "Change pitch (plain rate change)", style = MaterialTheme.typography.bodyMedium)
                Text(if (clip.keepPitch) "Voices keep their natural pitch." else "Like a tape: slow = deeper, fast = chipmunk.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
            }
            Switch(checked = clip.keepPitch, onCheckedChange = { vm.setKeepPitch(it) })
        }
    }
}

// ---------------- transitions ----------------
@Composable
fun TransitionPanel(clip: Clip, vm: EditorViewModel, project: Project) {
    val track = project.trackOf(clip.id)
    SectionLabel("Into this clip")
    val types = listOf(TransitionType.CUT, TransitionType.DISSOLVE, TransitionType.SLIDE_LEFT, TransitionType.SLIDE_RIGHT, TransitionType.WIPE, TransitionType.ZOOM, TransitionType.FADE_FROM_BLACK)
    val cur = clip.transitionIn?.type ?: TransitionType.CUT
    val maxDur = track?.let { t -> TimelineOps.previousClip(t, clip)?.let { TimelineOps.maxTransitionUs(it, clip) } } ?: (clip.durationUs / 2)
    var dur by remember(clip.id, clip.transitionIn?.durationUs) { mutableFloatStateOf(((clip.transitionIn?.durationUs ?: 1_000_000L).coerceAtMost(maxOf(maxDur, 100_000))) / 1_000_000f) }
    PillRow {
        types.forEach { t ->
            val blocker = if (t == TransitionType.CUT) null else TimelineOps.transitionBlocker(project, clip.id, t)
            Pill(t.label, cur == t, enabled = blocker == null) { vm.setTransition(if (t == TransitionType.CUT) null else Transition(t, (dur * 1_000_000).toLong())) }
        }
    }
    val why = types.filter { it != TransitionType.CUT }.firstNotNullOfOrNull { TimelineOps.transitionBlocker(project, clip.id, it) }
    if (why != null && why.isNotEmpty()) Text("Some transitions are unavailable: $why.", style = MaterialTheme.typography.bodySmall, color = Cf.Warn, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    if (clip.transitionIn != null) {
        LabeledSlider("Duration", dur.coerceIn(0.1f, maxOf(maxDur / 1_000_000f, 0.2f)), 0.1f..maxOf(maxDur / 1_000_000f, 0.2f), "${fmt(dur)} s", { dur = it }, { vm.setTransition(Transition(clip.transitionIn!!.type, (dur * 1_000_000).toLong())) })
        if (clip.transitionIn!!.type.overlaps) Text("The two clips overlap for ${fmt(clip.transitionIn!!.durationUs / 1_000_000f)} s, so the timeline gets that much shorter.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp))
    }
    SectionLabel("End of this clip")
    PillRow {
        Pill("Cut", clip.fadeToBlackUs == 0L) { vm.clearFadeToBlack() }
        Pill("Fade to black", clip.fadeToBlackUs > 0) { vm.setTransition(Transition(TransitionType.FADE_TO_BLACK, 700_000)) }
    }
}

// ---------------- effects ----------------
private val presets = listOf(
    "Original" to ColorAdjust(),
    "Warm" to ColorAdjust(temperature = 0.35f, saturation = 0.1f, contrast = 0.05f),
    "Cool" to ColorAdjust(temperature = -0.35f, tint = -0.05f, contrast = 0.05f),
    "Cinematic" to ColorAdjust(contrast = 0.2f, saturation = -0.15f, temperature = 0.12f, vignette = 0.35f, fade = 0.1f),
    "Vivid" to ColorAdjust(saturation = 0.45f, contrast = 0.15f, sharpness = 0.3f),
    "Vintage" to ColorAdjust(sepia = 0.55f, fade = 0.25f, vignette = 0.4f, contrast = -0.05f),
    "Faded" to ColorAdjust(fade = 0.45f, saturation = -0.2f, contrast = -0.1f),
    "Noir" to ColorAdjust(grayscale = true, contrast = 0.35f, vignette = 0.45f),
    "Dream" to ColorAdjust(blur = 0.12f, exposure = 0.3f, saturation = 0.2f, fade = 0.15f),
)

@Composable
fun EffectsPanel(clip: Clip, vm: EditorViewModel) {
    val a = clip.adjust
    SectionLabel("Looks")
    PillRow { presets.forEach { (n, p) -> Pill(n, a.preset == (if (n == "Original") null else n) && (a == p.copy(preset = if (n == "Original") null else n))) { vm.updateSelected("Look: $n") { it.copy(adjust = p.copy(preset = if (n == "Original") null else n)) } } } }
    SectionLabel("Adjust")
    fun upd(key: String, f: (ColorAdjust) -> ColorAdjust) = vm.updateSelected("Adjust", key) { it.copy(adjust = f(it.adjust).copy(preset = null)) }
    LabeledSlider("Brightness", a.brightness, -1f..1f, fmt(a.brightness), { v -> upd("b") { it.copy(brightness = v) } }, { vm.endGesture() })
    LabeledSlider("Contrast", a.contrast, -1f..1f, fmt(a.contrast), { v -> upd("c") { it.copy(contrast = v) } }, { vm.endGesture() })
    LabeledSlider("Saturation", a.saturation, -1f..1f, fmt(a.saturation), { v -> upd("s") { it.copy(saturation = v) } }, { vm.endGesture() })
    LabeledSlider("Exposure", a.exposure, -2f..2f, fmt(a.exposure) + " EV", { v -> upd("e") { it.copy(exposure = v) } }, { vm.endGesture() })
    LabeledSlider("Temperature", a.temperature, -1f..1f, fmt(a.temperature), { v -> upd("t") { it.copy(temperature = v) } }, { vm.endGesture() })
    LabeledSlider("Tint", a.tint, -1f..1f, fmt(a.tint), { v -> upd("ti") { it.copy(tint = v) } }, { vm.endGesture() })
    LabeledSlider("Sharpness", a.sharpness, 0f..1f, fmt(a.sharpness), { v -> upd("sh") { it.copy(sharpness = v) } }, { vm.endGesture() })
    LabeledSlider("Vignette", a.vignette, 0f..1f, fmt(a.vignette), { v -> upd("v") { it.copy(vignette = v) } }, { vm.endGesture() })
    LabeledSlider("Blur", a.blur, 0f..1f, fmt(a.blur), { v -> upd("bl") { it.copy(blur = v) } }, { vm.endGesture() })
    LabeledSlider("Fade", a.fade, 0f..1f, fmt(a.fade), { v -> upd("f") { it.copy(fade = v) } }, { vm.endGesture() })
    LabeledSlider("Sepia", a.sepia, 0f..1f, fmt(a.sepia), { v -> upd("se") { it.copy(sepia = v) } }, { vm.endGesture() })
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Grayscale", Modifier.weight(1f)); Switch(a.grayscale, { v -> upd("g") { it.copy(grayscale = v) }; vm.endGesture() })
    }
    Text("Effects are rendered by one shader used by both the preview and the export.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp, 4.dp))
}

// ---------------- transform ----------------
@Composable
fun TransformPanel(clip: Clip, vm: EditorViewModel) {
    val t = clip.transform
    val isOverlay = clip.type == ClipType.STICKER || clip.type == ClipType.TEXT
    fun upd(key: String, f: (Transform) -> Transform) = vm.updateSelected("Transform", key) { it.copy(transform = f(it.transform)) }
    if (!isOverlay) {
        SectionLabel("Framing")
        PillRow { Pill("Fit", t.fit == FitMode.FIT) { upd("fit") { it.copy(fit = FitMode.FIT) }; vm.endGesture() }; Pill("Fill (crop to frame)", t.fit == FitMode.FILL) { upd("fit") { it.copy(fit = FitMode.FILL) }; vm.endGesture() } }
    }
    SectionLabel("Rotate & flip")
    PillRow {
        Pill("⟲ 90°", false) { upd("rot") { it.copy(rotationDeg = ((it.rotationDeg - 90f) % 360f)) }; vm.endGesture() }
        Pill("⟳ 90°", false) { upd("rot") { it.copy(rotationDeg = ((it.rotationDeg + 90f) % 360f)) }; vm.endGesture() }
        Pill("Flip H", t.flipH) { upd("fh") { it.copy(flipH = !it.flipH) }; vm.endGesture() }
        Pill("Flip V", t.flipV) { upd("fv") { it.copy(flipV = !it.flipV) }; vm.endGesture() }
    }
    LabeledSlider("Rotation", t.rotationDeg.coerceIn(-180f, 180f), -180f..180f, "${t.rotationDeg.roundToInt()}°", { v -> upd("r") { it.copy(rotationDeg = (v / 5).roundToInt() * 5f) } }, { vm.endGesture() })
    SectionLabel("Size & position")
    LabeledSlider("Scale", t.scale, 0.1f..3f, "${fmt(t.scale)}x", { v -> upd("sc") { it.copy(scale = v) } }, { vm.endGesture() })
    LabeledSlider("Horizontal", t.posX, -1f..1f, fmt(t.posX), { v -> upd("px") { it.copy(posX = v) } }, { vm.endGesture() })
    LabeledSlider("Vertical", t.posY, -1f..1f, fmt(t.posY), { v -> upd("py") { it.copy(posY = v) } }, { vm.endGesture() })
    LabeledSlider("Opacity", t.opacity, 0f..1f, "${(t.opacity * 100).roundToInt()}%", { v -> upd("op") { it.copy(opacity = v) } }, { vm.endGesture() })
    if (!isOverlay) {
        SectionLabel("Crop")
        LabeledSlider("Left", t.cropLeft, 0f..0.45f, "${(t.cropLeft * 100).roundToInt()}%", { v -> upd("cl") { it.copy(cropLeft = v) } }, { vm.endGesture() })
        LabeledSlider("Right", t.cropRight, 0f..0.45f, "${(t.cropRight * 100).roundToInt()}%", { v -> upd("cr") { it.copy(cropRight = v) } }, { vm.endGesture() })
        LabeledSlider("Top", t.cropTop, 0f..0.45f, "${(t.cropTop * 100).roundToInt()}%", { v -> upd("ct") { it.copy(cropTop = v) } }, { vm.endGesture() })
        LabeledSlider("Bottom", t.cropBottom, 0f..0.45f, "${(t.cropBottom * 100).roundToInt()}%", { v -> upd("cb") { it.copy(cropBottom = v) } }, { vm.endGesture() })
    }
    Box(Modifier.padding(16.dp, 8.dp)) { GhostButton("Reset transform") { upd("reset") { Transform() }; vm.endGesture() } }
}

// ---------------- text ----------------
@Composable
fun TextPanel(clip: Clip, vm: EditorViewModel) {
    val l = clip.text
    if (l == null) { Text("Select a text clip to edit it, or tap Text to add one.", color = Cf.Muted, modifier = Modifier.padding(16.dp)); return }
    fun upd(key: String? = null, f: (TextLayer) -> TextLayer) = vm.updateSelected("Edit text", key) { it.copy(text = f(it.text ?: TextLayer())) }
    OutlinedTextField(l.text, { v -> upd("txt") { it.copy(text = v) } }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), minLines = 1, maxLines = 3)
    SectionLabel("Font")
    PillRow { Fonts.families.forEach { (k, n) -> Pill(n, l.font == k) { upd { it.copy(font = k) } } }; Pill("Bold", l.bold) { upd { it.copy(bold = !it.bold) } }; Pill("Italic", l.italic) { upd { it.copy(italic = !it.italic) } } }
    LabeledSlider("Size", l.sizeFrac, 0.02f..0.3f, "${(l.sizeFrac * 100).roundToInt()}%", { v -> upd("sz") { it.copy(sizeFrac = v) } }, { vm.endGesture() })
    SectionLabel("Colour")
    Swatches(l.color) { c -> upd { it.copy(color = c) } }
    SectionLabel("Layout")
    PillRow { TextAlign.values().forEach { a -> Pill(a.name.lowercase().replaceFirstChar { it.uppercase() }, l.align == a) { upd { it.copy(align = a) } } } }
    LabeledSlider("Letter spacing", l.letterSpacing, 0f..0.4f, fmt(l.letterSpacing), { v -> upd("ls") { it.copy(letterSpacing = v) } }, { vm.endGesture() })
    SectionLabel("Style")
    PillRow { Pill("Shadow", l.shadow) { upd { it.copy(shadow = !it.shadow) } } }
    LabeledSlider("Outline", l.outlineWidth, 0f..0.2f, fmt(l.outlineWidth), { v -> upd("ol") { it.copy(outlineWidth = v) } }, { vm.endGesture() })
    if (l.outlineWidth > 0f) Swatches(l.outlineColor) { c -> upd { it.copy(outlineColor = c) } }
    Text("Background", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    Swatches(l.background, none = true) { c -> upd { it.copy(background = if (c == 0) 0 else (c and 0x00FFFFFF) or (0xB0 shl 24)) } }
    val t = clip.transform
    LabeledSlider("Opacity", t.opacity, 0f..1f, "${(t.opacity * 100).roundToInt()}%", { v -> vm.updateSelected("Opacity", "op") { it.copy(transform = it.transform.copy(opacity = v)) } }, { vm.endGesture() })
    LabeledSlider("Rotation", t.rotationDeg, -45f..45f, "${t.rotationDeg.roundToInt()}°", { v -> vm.updateSelected("Rotation", "rot") { it.copy(transform = it.transform.copy(rotationDeg = v)) } }, { vm.endGesture() })
    LabeledSlider("Horizontal", t.posX, -1f..1f, fmt(t.posX), { v -> vm.updateSelected("Position", "px") { it.copy(transform = it.transform.copy(posX = v)) } }, { vm.endGesture() })
    LabeledSlider("Vertical", t.posY, -1f..1f, fmt(t.posY), { v -> vm.updateSelected("Position", "py") { it.copy(transform = it.transform.copy(posY = v)) } }, { vm.endGesture() })
    SectionLabel("Animation")
    Text("Enter", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp))
    PillRow { TextAnim.values().forEach { a -> Pill(a.label, l.animIn == a) { upd { it.copy(animIn = a) } } } }
    Text("Exit", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp))
    PillRow { TextAnim.values().filter { it != TextAnim.TYPEWRITER }.forEach { a -> Pill(a.label, l.animOut == a) { upd { it.copy(animOut = a) } } } }
    LabeledSlider("Animation length", l.animDurUs / 1_000_000f, 0.1f..1.5f, "${fmt(l.animDurUs / 1_000_000f)} s", { v -> upd("ad") { it.copy(animDurUs = (v * 1_000_000).toLong()) } }, { vm.endGesture() })
    SectionLabel("Timing")
    LabeledSlider("Duration", clip.durationUs / 1_000_000f, 0.5f..15f, "${fmt(clip.durationUs / 1_000_000f, 1)} s", { v -> vm.trimEndGesture(clip.id, clip.startUs + (v * 1_000_000).toLong()) }, { vm.endGesture() })
}

// ---------------- audio ----------------
@Composable
fun AudioPanel(clip: Clip?, vm: EditorViewModel, onRecordToggle: () -> Unit, recordingLevel: Float?, recordingElapsedUs: Long, project: Project) {
    SectionLabel("Record")
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val rec = recordingLevel != null
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (rec) Cf.Danger else Cf.Panel2).border(1.dp, Cf.Line, CircleShape).clickable(onClick = onRecordToggle).semantics { contentDescription = if (rec) "Stop recording" else "Record voice-over" }, contentAlignment = Alignment.Center) {
            CfIcon(if (rec) Ic.Stop else Ic.Mic, Color.White, 22.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(if (rec) "Recording… ${app.clipforge.core.common.formatTime(recordingElapsedUs)}" else "Voice-over starts at the playhead", style = MaterialTheme.typography.bodyMedium)
            if (rec) LinearProgressIndicator(progress = { (recordingLevel ?: 0f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp), color = Cf.Danger, trackColor = Cf.Line)
            else Text("The video plays while you record so you can narrate along.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
        }
    }
    if (clip == null || (clip.type != ClipType.AUDIO && clip.type != ClipType.VIDEO)) { Text("Select an audio or video clip to adjust its sound.", color = Cf.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp)); return }
    SectionLabel("Clip audio")
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text("Mute", Modifier.weight(1f)); Switch(clip.muted, { v -> vm.updateSelected("Mute") { it.copy(muted = v) } }) }
    LabeledSlider("Volume", clip.volume, 0f..2f, "${(clip.volume * 100).roundToInt()}%", { v -> vm.updateSelected("Volume", "vol") { it.copy(volume = v) } }, { vm.endGesture() })
    val maxFade = (clip.durationUs / 2 / 1_000_000f).coerceAtLeast(0.2f)
    LabeledSlider("Fade in", clip.fadeInUs / 1_000_000f, 0f..maxFade, "${fmt(clip.fadeInUs / 1_000_000f, 1)} s", { v -> vm.updateSelected("Fade in", "fi") { it.copy(fadeInUs = (v * 1_000_000).toLong()) } }, { vm.endGesture() })
    LabeledSlider("Fade out", clip.fadeOutUs / 1_000_000f, 0f..maxFade, "${fmt(clip.fadeOutUs / 1_000_000f, 1)} s", { v -> vm.updateSelected("Fade out", "fo") { it.copy(fadeOutUs = (v * 1_000_000).toLong()) } }, { vm.endGesture() })
    if (clip.type == ClipType.VIDEO && project.asset(clip.assetId)?.hasAudio == true) Box(Modifier.padding(16.dp, 4.dp)) { GhostButton("Extract audio to its own clip") { vm.extractAudio() } }
    if (clip.type == ClipType.AUDIO) {
        SectionLabel("Position on timeline")
        PillRow {
            Pill("−1 s", false) { vm.moveClipGesture(clip.id, clip.startUs - 1_000_000, null); vm.endGesture() }
            Pill("−0.1 s", false) { vm.moveClipGesture(clip.id, clip.startUs - 100_000, null); vm.endGesture() }
            Pill("+0.1 s", false) { vm.moveClipGesture(clip.id, clip.startUs + 100_000, null); vm.endGesture() }
            Pill("+1 s", false) { vm.moveClipGesture(clip.id, clip.startUs + 1_000_000, null); vm.endGesture() }
            Pill("Start at playhead", false) { vm.moveClipGesture(clip.id, vm.playheadUs.value, null); vm.endGesture() }
        }
        Text("Starts at ${app.clipforge.core.common.formatTime(clip.startUs, true)} · length ${app.clipforge.core.common.formatTime(clip.durationUs, true)}", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

// ---------------- aspect ----------------
@Composable
fun AspectPanel(project: Project, vm: EditorViewModel) {
    SectionLabel("Project aspect ratio")
    PillRow { AspectRatio.presets.forEach { a -> Pill(a.label, project.aspect.w == a.w && project.aspect.h == a.h) { vm.setAspect(a) } } }
    var w by remember { mutableStateOf(project.aspect.w.toString()) }; var h by remember { mutableStateOf(project.aspect.h.toString()) }
    SectionLabel("Custom")
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(w, { w = it.filter(Char::isDigit).take(2) }, Modifier.width(80.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("W") })
        Text(":"); OutlinedTextField(h, { h = it.filter(Char::isDigit).take(2) }, Modifier.width(80.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("H") })
        GhostButton("Apply", enabled = (w.toIntOrNull() ?: 0) > 0 && (h.toIntOrNull() ?: 0) > 0) { vm.setAspect(AspectRatio.custom(w.toInt(), h.toInt())) }
    }
    Text("Clips are fitted (letterboxed) or filled (cropped) into this frame — see Transform. Changes apply to preview and export.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp))
}

// ---------------- tracks ----------------
@Composable
fun TracksPanel(project: Project, vm: EditorViewModel) {
    displayTracks(project).forEach { t ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t.name, Modifier.weight(1f).padding(start = 4.dp)); Text("${t.clips.size} clip${if (t.clips.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
            IconBtn(if (t.visible) Ic.Eye else Ic.EyeOff, if (t.visible) "Hide ${t.name}" else "Show ${t.name}") { vm.toggleTrackVisible(t.id) }
            IconBtn(if (t.locked) Ic.Lock else Ic.Unlock, if (t.locked) "Unlock ${t.name}" else "Lock ${t.name}") { vm.toggleTrackLock(t.id) }
            if (t.clips.isEmpty() && project.tracks.count { it.kind == t.kind } > 1) IconBtn(Ic.Trash, "Remove ${t.name}", tint = Cf.Danger) { vm.removeTrack(t.id) }
        }
    }
    PillRow { Pill("+ Video track", false) { vm.addTrack(TrackKind.VIDEO) }; Pill("+ Audio track", false) { vm.addTrack(TrackKind.AUDIO) }; Pill("+ Overlay track", false) { vm.addTrack(TrackKind.TEXT) } }
    Text("Hidden video/overlay tracks are not rendered in preview or export; hidden audio tracks are silent. Up to ${app.clipforge.render.RenderPlanner.MAX_VIDEO_LANES} video layers render at once (device decoder limit; a track with transitions uses two).", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(16.dp, 4.dp))
}

// ---------------- assets ----------------
@Composable
fun AssetsPanel(project: Project, missingIds: Set<String>, onRelink: (MediaAsset) -> Unit) {
    if (project.assets.isEmpty()) Text("No media imported yet.", color = Cf.Muted, modifier = Modifier.padding(16.dp))
    project.assets.forEach { a ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            CfIcon(when (a.kind) { MediaKind.VIDEO -> Ic.Film; MediaKind.IMAGE -> Ic.Image; MediaKind.AUDIO -> Ic.Music }, if (a.id in missingIds) Cf.Danger else Cf.Muted)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(a.displayName, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                Text(buildString {
                    append(a.kind.name.lowercase()); if (a.width > 0) append(" · ${a.displayWidth}×${a.displayHeight}"); if (a.durationUs > 0) append(" · ${app.clipforge.core.common.formatTime(a.durationUs)}")
                    a.videoCodec?.let { append(" · ${it.removePrefix("video/")}") }; a.audioCodec?.let { append(" · ${it.removePrefix("audio/")}") }; if (a.frameRate > 0) append(" · ${a.frameRate.roundToInt()} fps")
                    if (a.isPrivateCopy) append(" · private copy")
                }, style = MaterialTheme.typography.bodySmall, color = Cf.Muted)
                if (a.id in missingIds) Text("File missing or no longer accessible", style = MaterialTheme.typography.bodySmall, color = Cf.Danger)
            }
            if (a.id in missingIds) GhostButton("Relink") { onRelink(a) }
        }
    }
}
