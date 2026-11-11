package app.clipforge.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.clipforge.core.common.formatTime
import app.clipforge.core.design.*
import app.clipforge.core.model.*
import app.clipforge.core.timeline.TimelineOps
import app.clipforge.core.timeline.Viewport
import app.clipforge.core.timeline.snapTime
import app.clipforge.media.ThumbnailCache
import app.clipforge.media.Waveform
import app.clipforge.media.WaveformExtractor
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Rows are drawn top (highest overlay) → bottom: text/sticker tracks, video tracks (top layer first), audio tracks. */
fun displayTracks(p: Project): List<Track> =
    p.tracks.filter { it.kind == TrackKind.TEXT }.reversed() + p.tracks.filter { it.kind == TrackKind.VIDEO }.reversed() + p.tracks.filter { it.kind == TrackKind.AUDIO }

object TL {
    const val RULER_DP = 26f
    const val GAP_DP = 3f
    fun rowDp(k: TrackKind) = when (k) { TrackKind.VIDEO -> 54f; TrackKind.AUDIO -> 42f; TrackKind.TEXT -> 34f }
}

private sealed interface Hit {
    data object Ruler : Hit
    data object Playhead : Hit
    data class Handle(val clipId: String, val start: Boolean) : Hit
    data class OnClip(val clipId: String) : Hit
    data object Empty : Hit
}

class TimelineCallbacks(
    val onSelect: (String?) -> Unit, val onSeek: (Long) -> Unit, val onViewport: (Viewport) -> Unit,
    val onGestureBegin: () -> Unit, val onGestureEnd: () -> Unit,
    val onMove: (String, Long, String?) -> Unit, val onTrimStart: (String, Long) -> Unit, val onTrimEnd: (String, Long) -> Unit,
)

@Composable
fun TimelineView(
    project: Project, selectedId: String?, playheadUs: Long, viewport: Viewport, cb: TimelineCallbacks,
    thumbs: ThumbnailCache, waves: WaveformExtractor, snapping: Boolean, showThumbs: Boolean, haptics: Boolean, onWidth: (Float) -> Unit,
) {
    val density = LocalDensity.current
    val hap = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val rows = displayTracks(project)
    val rowPx = rows.map { with(density) { TL.rowDp(it.kind).dp.toPx() } }
    val gapPx = with(density) { TL.GAP_DP.dp.toPx() }
    val rulerPx = with(density) { TL.RULER_DP.dp.toPx() }
    val handlePx = with(density) { 14.dp.toPx() }
    val slop = with(density) { 8.dp.toPx() }
    val totalHeightDp = TL.RULER_DP + rows.sumOf { TL.rowDp(it.kind).toDouble() + TL.GAP_DP }.toFloat() + 8f

    val images = remember { mutableStateMapOf<String, ImageBitmap>() }
    val waveMap = remember { mutableStateMapOf<String, Waveform>() }
    var widthPx by remember { mutableFloatStateOf(0f) }
    var snapGuide by remember { mutableStateOf<Long?>(null) }

    val vp by rememberUpdatedState(viewport); val prj by rememberUpdatedState(project); val sel by rememberUpdatedState(selectedId)
    val rowsState by rememberUpdatedState(rows); val ph by rememberUpdatedState(playheadUs)

    // ---- thumbnails (cancellable, cached) and waveforms
    LaunchedEffect(showThumbs) {
        snapshotFlow { Triple(prj.tracks, vp.startUs / 400_000L to vp.usPerPx, widthPx) }.collectLatest { (_, _, w) ->
            if (w <= 0f) return@collectLatest
            val v = vp
            for (t in prj.tracks) for (c in t.clips) {
                val a = prj.asset(c.assetId) ?: continue
                if (c.type == ClipType.AUDIO) { if (waveMap[a.id] == null) waves.load(a)?.let { waveMap[a.id] = it }; continue }
                if (!showThumbs || (c.type != ClipType.VIDEO && c.type != ClipType.IMAGE)) continue
                val x0 = v.timeToPx(c.startUs); val x1 = v.timeToPx(c.endUs)
                if (x1 < 0 || x0 > w) continue
                val rowH = with(density) { TL.rowDp(TrackKind.VIDEO).dp.toPx() }
                val tileW = rowH * (a.displayWidth.coerceAtLeast(1).toFloat() / a.displayHeight.coerceAtLeast(1)).coerceIn(0.5f, 2.5f)
                var x = max(x0, 0f).let { x0 + kotlin.math.floor((it - x0) / tileW) * tileW }
                while (x < minOf(x1, w)) {
                    val srcT = if (c.type == ClipType.IMAGE) 0L else TimelineOps.timelineToSource(c, v.pxToTime(x + tileW / 2)).coerceIn(0, maxOf(a.durationUs - 1, 0))
                    val key = if (c.type == ClipType.IMAGE) "${a.id}@img" else "${a.id}@${srcT / ThumbnailCache.BUCKET_US}"
                    if (images[key] == null) thumbs.get(a, srcT, 96)?.let { images[key] = it.asImageBitmap() }
                    x += tileW
                }
            }
        }
    }

    fun rowTop(i: Int): Float { var y = rulerPx; for (k in 0 until i) y += rowPx[k] + gapPx; return y }
    fun rowAt(y: Float): Int { for (i in rows.indices) { val t = rowTop(i); if (y >= t - gapPx / 2 && y <= t + rowPx[i] + gapPx / 2) return i }; return -1 }

    fun hitTest(pos: Offset): Hit {
        if (pos.y < rulerPx) return Hit.Ruler
        val phx = vp.timeToPx(ph)
        val ri = rowAt(pos.y)
        if (ri >= 0) {
            val track = rowsState[ri]
            // selected clip handles take priority
            sel?.let { id -> track.clips.firstOrNull { it.id == id }?.let { c ->
                val x0 = vp.timeToPx(c.startUs); val x1 = vp.timeToPx(c.endUs)
                if (abs(pos.x - x0) <= handlePx) return Hit.Handle(id, true)
                if (abs(pos.x - x1) <= handlePx) return Hit.Handle(id, false)
            } }
            val hit = track.clips.sortedByDescending { it.startUs }.firstOrNull { pos.x >= vp.timeToPx(it.startUs) && pos.x <= vp.timeToPx(it.endUs) }
            if (hit != null) return Hit.OnClip(hit.id)
        }
        if (abs(pos.x - phx) <= handlePx) return Hit.Playhead
        return Hit.Empty
    }

    Row(Modifier.fillMaxWidth().height(totalHeightDp.dp.coerceAtMost(260.dp)).background(Cf.Panel)) {
        // ---- track header gutter
        Column(Modifier.width(34.dp).verticalScroll(rememberScrollState(), enabled = false)) {
            Spacer(Modifier.height(TL.RULER_DP.dp))
            rows.forEach { t ->
                Box(Modifier.height(TL.rowDp(t.kind).dp).padding(top = 0.dp).fillMaxWidth().semantics { contentDescription = "${t.name} track${if (!t.visible) ", hidden" else ""}${if (t.locked) ", locked" else ""}" }, contentAlignment = Alignment.Center) {
                    Text(when (t.kind) { TrackKind.VIDEO -> "V"; TrackKind.AUDIO -> "A"; TrackKind.TEXT -> "T" } + (if (!t.visible) "×" else if (t.locked) "•" else ""),
                        style = MaterialTheme.typography.labelSmall, color = if (t.visible) Cf.Muted else Cf.Danger)
                }
                Spacer(Modifier.height(TL.GAP_DP.dp))
            }
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().onSizeChanged { widthPx = it.width.toFloat(); onWidth(it.width.toFloat()) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val hit = hitTest(down.position)
                    val startVp = vp
                    var dragging = false
                    var totalDx = 0f; var totalDy = 0f
                    var lastDist = 0f
                    val startClip = (hit as? Hit.OnClip)?.let { prj.clip(it.clipId) } ?: (hit as? Hit.Handle)?.let { prj.clip(it.clipId) }
                    val startTrack = startClip?.let { prj.trackOf(it.id) }
                    var lastSnap: Long? = null
                    var began = false
                    val canDragClip = hit is Hit.OnClip && hit.clipId == sel
                    var pinching = false
                    var moved = false
                    do {
                        val ev = awaitPointerEvent()
                        val active = ev.changes.filter { it.pressed }
                        if (active.size >= 2) {                      // pinch zoom + two-finger pan
                            pinching = true; moved = true
                            val a = active[0]; val b = active[1]
                            val dist = sqrt((a.position.x - b.position.x).let { it * it } + (a.position.y - b.position.y).let { it * it })
                            val centroid = Offset((a.position.x + b.position.x) / 2, (a.position.y + b.position.y) / 2)
                            val prevC = Offset((a.previousPosition.x + b.previousPosition.x) / 2, (a.previousPosition.y + b.previousPosition.y) / 2)
                            if (lastDist > 0f && dist > 0f) {
                                var v = vp.zoomAround(centroid.x, dist / lastDist)
                                v = v.copy(startUs = (v.startUs - v.pxToDuration(centroid.x - prevC.x)).coerceAtLeast(0))
                                cb.onViewport(v)
                            }
                            lastDist = dist; ev.changes.forEach { it.consume() }
                            continue
                        }
                        if (pinching) { if (active.isEmpty()) break else continue }
                        val ch: PointerInputChange = ev.changes.firstOrNull { it.id == down.id } ?: break
                        val delta = ch.positionChange()
                        totalDx += delta.x; totalDy += delta.y
                        if (!dragging && (abs(totalDx) > slop || abs(totalDy) > slop)) dragging = true
                        if (dragging) {
                            moved = true
                            when {
                                hit is Hit.Ruler || hit is Hit.Playhead -> { cb.onSeek(vp.pxToTime(ch.position.x).coerceAtLeast(0)); ch.consume() }
                                hit is Hit.Handle && startClip != null -> {
                                    if (!began) { cb.onGestureBegin(); began = true }
                                    val pts = if (snapping) TimelineOps.snapPoints(prj, startClip.id, ph) else emptyList()
                                    val raw = (if (hit.start) startClip.startUs else startClip.endUs) + startVp.pxToDuration(totalDx)
                                    val snapped = snapTime(raw, pts, startVp.pxToDuration(10f))
                                    if (snapped != raw) { if (lastSnap != snapped && haptics) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove); lastSnap = snapped; snapGuide = snapped } else { lastSnap = null; snapGuide = null }
                                    if (hit.start) cb.onTrimStart(startClip.id, snapped) else cb.onTrimEnd(startClip.id, snapped)
                                    ch.consume()
                                }
                                canDragClip && startClip != null && startTrack != null -> {
                                    if (!began) { cb.onGestureBegin(); began = true }
                                    val pts = if (snapping) TimelineOps.snapPoints(prj, startClip.id, ph) else emptyList()
                                    val raw = startClip.startUs + startVp.pxToDuration(totalDx)
                                    val th = startVp.pxToDuration(10f)
                                    val sStart = snapTime(raw, pts, th); val sEnd = snapTime(raw + startClip.durationUs, pts, th) - startClip.durationUs
                                    val newStart = if (sStart != raw) sStart else if (sEnd != raw) sEnd else raw
                                    val guide = if (sStart != raw) sStart else if (sEnd != raw) sEnd + startClip.durationUs else null
                                    if (guide != null && guide != lastSnap && haptics) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastSnap = guide; snapGuide = guide
                                    val ri = rowAt(down.position.y + totalDy)
                                    val target = rowsState.getOrNull(ri)?.takeIf { it.id != startTrack.id && it.kind == startTrack.kind }?.id
                                    cb.onMove(startClip.id, newStart.coerceAtLeast(0), target)
                                    ch.consume()
                                }
                                else -> {                                // drag empty space or unselected clip = scroll
                                    if (abs(delta.x) >= abs(delta.y)) {
                                        cb.onViewport(vp.copy(startUs = (vp.startUs - vp.pxToDuration(delta.x)).coerceIn(0, maxOf(prj.durationUs + 5_000_000L, 0))))
                                        ch.consume()
                                    }
                                }
                            }
                        }
                    } while (ev.changes.any { it.pressed })
                    snapGuide = null
                    if (began) cb.onGestureEnd()
                    if (!moved) {
                        when (hit) {
                            is Hit.OnClip -> { if (haptics) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove); cb.onSelect(hit.clipId) }
                            is Hit.Ruler -> cb.onSeek(vp.pxToTime(down.position.x).coerceAtLeast(0))
                            is Hit.Empty -> { cb.onSelect(null); cb.onSeek(vp.pxToTime(down.position.x).coerceAtLeast(0)) }
                            else -> {}
                        }
                    }
                }
            }.semantics { contentDescription = "Timeline" }) {
            drawTimeline(project, rows, rowPx, gapPx, rulerPx, viewport, selectedId, playheadUs, images, waveMap, measurer, snapGuide, with(density) { 6.dp.toPx() }, handlePx)
        }
    }
}

private val rulerSteps = longArrayOf(100_000, 250_000, 500_000, 1_000_000, 2_000_000, 5_000_000, 10_000_000, 15_000_000, 30_000_000, 60_000_000, 120_000_000, 300_000_000, 600_000_000)

private fun DrawScope.drawTimeline(
    p: Project, rows: List<Track>, rowPx: List<Float>, gapPx: Float, rulerPx: Float, v: Viewport, selectedId: String?, playheadUs: Long,
    images: Map<String, ImageBitmap>, waves: Map<String, Waveform>, tm: TextMeasurer, snapGuide: Long?, radius: Float, handlePx: Float,
) {
    val w = size.width
    // ruler
    drawRect(Cf.Panel2, Offset.Zero, Size(w, rulerPx))
    val step = rulerSteps.firstOrNull { v.durationToPx(it) >= 80f } ?: rulerSteps.last()
    var t = (v.startUs / step) * step
    val label = TextStyle(color = Cf.Muted, fontSize = 9.sp)
    while (v.timeToPx(t) < w) {
        val x = v.timeToPx(t)
        if (x >= -40f) {
            drawLine(Cf.Muted, Offset(x, rulerPx - 9f), Offset(x, rulerPx), 1f)
            drawText(tm, formatTime(t).removeSuffix(".0"), Offset(x + 3f, 2f), label)
            for (k in 1..4) { val mx = v.timeToPx(t + step * k / 5); drawLine(Cf.Line, Offset(mx, rulerPx - 4f), Offset(mx, rulerPx), 1f) }
        }
        t += step
    }
    var y = rulerPx
    rows.forEachIndexed { i, track ->
        val h = rowPx[i]
        drawRect(if (i % 2 == 0) Color(0xFF13151A) else Color(0xFF111318), Offset(0f, y), Size(w, h))
        for (c in track.clips) {
            val x0 = v.timeToPx(c.startUs); val x1 = v.timeToPx(c.endUs)
            if (x1 < -2f || x0 > w + 2f) continue
            val sel = c.id == selectedId
            val base = when (c.type) { ClipType.VIDEO -> Cf.VideoClip; ClipType.IMAGE -> Cf.ImageClip; ClipType.AUDIO -> Cf.AudioClip; ClipType.TEXT -> Cf.TextClip; ClipType.STICKER -> Cf.StickerClip }
            val dim = if (!track.visible) 0.35f else 1f
            val rect = Offset(x0, y) to Size(max(x1 - x0, 2f), h)
            val rr = CornerRadius(radius)
            drawRoundRect(base.copy(alpha = dim), rect.first, rect.second, rr)
            clipRect(max(x0, 0f), y, minOf(x1, w), y + h) {
                val a = p.asset(c.assetId)
                if (a != null && (c.type == ClipType.VIDEO || c.type == ClipType.IMAGE)) {
                    val tileW = h * (a.displayWidth.coerceAtLeast(1).toFloat() / a.displayHeight.coerceAtLeast(1)).coerceIn(0.5f, 2.5f)
                    var x = x0 + kotlin.math.floor((max(x0, 0f) - x0) / tileW) * tileW
                    while (x < minOf(x1, w)) {
                        val srcT = if (c.type == ClipType.IMAGE) 0L else TimelineOps.timelineToSource(c, v.pxToTime(x + tileW / 2)).coerceIn(0, maxOf(a.durationUs - 1, 0))
                        val key = if (c.type == ClipType.IMAGE) "${a.id}@img" else "${a.id}@${srcT / ThumbnailCache.BUCKET_US}"
                        images[key]?.let { img -> drawImage(img, dstOffset = IntOffset(x.toInt(), y.toInt()), dstSize = IntSize(tileW.toInt() + 1, h.toInt()), alpha = 0.78f * dim) }
                        x += tileW
                    }
                    drawRect(Color.Black.copy(alpha = 0.18f), Offset(x0, y), Size(x1 - x0, h))
                }
                if (a != null && c.type == ClipType.AUDIO) {
                    val wf = waves[a.id]
                    if (wf != null) {
                        var x = max(x0, 0f)
                        val mid = y + h / 2
                        while (x < minOf(x1, w)) {
                            val s0 = TimelineOps.timelineToSource(c, v.pxToTime(x)); val s1 = TimelineOps.timelineToSource(c, v.pxToTime(x + 2f))
                            val pk = wf.maxIn(s0, s1).coerceIn(0.02f, 1f)
                            val gain = com.google.common.primitives.Floats.constrainToRange(app.clipforge.render.FadeGain.gainAt(v.pxToTime(x) - c.startUs, c.durationUs, c.volume.coerceAtLeast(0f), c.fadeInUs, c.fadeOutUs), 0f, 1.5f)
                            val hh = (h * 0.42f * pk * gain.coerceAtMost(1f)).coerceAtLeast(1f)
                            drawLine(Color(0xFF7CF0CF).copy(alpha = 0.9f * dim), Offset(x, mid - hh), Offset(x, mid + hh), 1.6f)
                            x += 3f
                        }
                    } else drawText(tm, "…", Offset(x0 + 6f, y + 4f), TextStyle(color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp))
                }
                // label + badges
                val badge = buildString {
                    if (c.speed != 1.0) append("${"%.2g".format(c.speed)}x ")
                    if (c.type == ClipType.TEXT) append(c.text?.text?.take(24) ?: "") else if (c.label.isNotBlank()) append(c.label)
                }
                if (badge.isNotEmpty() && x1 - x0 > 30f) drawText(tm, badge, Offset(max(x0, 0f) + 6f, y + 3f), TextStyle(color = Color.White, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1, softWrap = false,
                    size = Size((minOf(x1, w) - max(x0, 0f) - 8f).coerceAtLeast(1f), 40f))
                // transition overlap marker: hatch X
                if (c.overlapUs > 0) {
                    val ox = v.timeToPx(c.startUs + c.overlapUs)
                    drawRect(Color.White.copy(alpha = 0.22f), Offset(x0, y), Size(ox - x0, h))
                    drawLine(Color.White, Offset(x0, y + h), Offset(ox, y), 2f); drawLine(Color.White, Offset(x0, y), Offset(ox, y + h), 2f)
                } else if (c.transitionIn != null) {
                    drawPath(Path().apply { moveTo(x0, y); lineTo(x0 + 14f, y); lineTo(x0, y + 14f); close() }, Color.White.copy(alpha = 0.9f))
                }
                if (c.fadeToBlackUs > 0) { val fx = v.timeToPx(c.endUs - c.fadeToBlackUs); drawPath(Path().apply { moveTo(x1, y); lineTo(fx, y + h); lineTo(x1, y + h); close() }, Color.Black.copy(alpha = 0.55f)) }
                if (c.type == ClipType.AUDIO || c.type == ClipType.VIDEO) {
                    if (c.fadeInUs > 0) { val fx = v.timeToPx(c.startUs + c.fadeInUs); drawLine(Color.White.copy(0.9f), Offset(x0, y + h), Offset(fx, y + 2f), 1.5f) }
                    if (c.fadeOutUs > 0) { val fx = v.timeToPx(c.endUs - c.fadeOutUs); drawLine(Color.White.copy(0.9f), Offset(fx, y + 2f), Offset(x1, y + h), 1.5f) }
                }
            }
            if (sel) {
                drawRoundRect(Color.White, rect.first, rect.second, rr, style = Stroke(2.5f))
                val hw = 7f
                drawRoundRect(Color.White, Offset(x0 - hw / 2, y + h * 0.2f), Size(hw, h * 0.6f), CornerRadius(3f))
                drawRoundRect(Color.White, Offset(x1 - hw / 2, y + h * 0.2f), Size(hw, h * 0.6f), CornerRadius(3f))
            }
        }
        y += h + gapPx
    }
    snapGuide?.let { s -> val x = v.timeToPx(s); drawLine(Cf.Warn, Offset(x, 0f), Offset(x, size.height), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))) }
    // playhead with glow + handle
    val px = v.timeToPx(playheadUs)
    if (px >= -10f && px <= w + 10f) {
        drawLine(Cf.Playhead.copy(alpha = 0.25f), Offset(px, 0f), Offset(px, size.height), 7f)
        drawLine(Cf.Playhead, Offset(px, 0f), Offset(px, size.height), 2.5f)
        drawCircle(Cf.Playhead, 7f, Offset(px, rulerPx / 2 + 2f))
        drawCircle(Color.White, 2.5f, Offset(px, rulerPx / 2 + 2f))
    }
}
