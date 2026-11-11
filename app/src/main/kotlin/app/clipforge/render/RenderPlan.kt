package app.clipforge.render

import app.clipforge.core.model.*
import app.clipforge.core.timeline.OutputSize

/**
 * Pure description of what to render, derived from the [Project]. Both the live preview and the export build their
 * Media3 `Composition` from the *same* plan, which is what keeps preview and export in agreement.
 *
 * Video tracks become "lanes" (one Media3 sequence each, composited bottom → top). A track whose clips overlap
 * (because of a transition) uses two lanes so the incoming and outgoing clip can both be on screen.
 */
sealed interface LaneEntry {
    data class Gap(val durationUs: Long) : LaneEntry
    data class Item(
        val clip: Clip, val asset: MediaAsset,
        /** Effective audio fades, including the automatic audio crossfade over a transition overlap. */
        val audioFadeInUs: Long, val audioFadeOutUs: Long,
        /** Role of this clip in a transition shader (e.g. wipe), local-time based. */
        val transitionIn: Transition?, val overlapOutUs: Long,
        /** WIPE: this clip is on top while it enters (reveal mask) / while it leaves (erase mask). */
        val wipeReveal: Boolean = false, val wipeErase: Boolean = false,
    ) : LaneEntry
}

data class VideoLane(val index: Int, val trackId: String, val entries: List<LaneEntry>)
data class AudioLane(val trackId: String, val entries: List<LaneEntry>)

/** A time span during which two lanes are cross-composited. */
data class TransitionSpan(val outLane: Int, val inLane: Int, val type: TransitionType, val startUs: Long, val endUs: Long) {
    val durationUs get() = endUs - startUs
    fun progress(t: Long) = ((t - startUs).toDouble() / durationUs).coerceIn(0.0, 1.0).toFloat()
}

data class RenderPlan(
    val canvas: OutputSize,
    val videoLanes: List<VideoLane>,
    val audioLanes: List<AudioLane>,
    val transitions: List<TransitionSpan>,
    val overlays: List<Clip>,
    val durationUs: Long,
    /** Human-readable caveats found while planning (surfaced in the UI, never silently dropped). */
    val warnings: List<String>,
) {
    val isEmpty get() = videoLanes.all { l -> l.entries.none { it is LaneEntry.Item } } && audioLanes.all { l -> l.entries.none { it is LaneEntry.Item } }
    fun hasVideo() = videoLanes.any { l -> l.entries.any { it is LaneEntry.Item } }
}

object RenderPlanner {
    /** Hardware decoders on mid-range phones typically allow ~4 concurrent instances; keep headroom for the encoder. */
    const val MAX_VIDEO_LANES = 4

    fun plan(p: Project, canvas: OutputSize): RenderPlan {
        val warnings = ArrayList<String>()
        val lanes = ArrayList<VideoLane>()
        val spans = ArrayList<TransitionSpan>()
        var overlayClips = ArrayList<Clip>()
        val audio = ArrayList<AudioLane>()

        for (track in p.tracks) {
            when (track.kind) {
                TrackKind.VIDEO -> if (track.visible) {
                    val sorted = track.sortedClips.filter { it.assetOk(p) }
                    if (sorted.isEmpty()) continue
                    // lane assignment: alternate lane across an overlap, otherwise stay in lane A
                    val laneOf = IntArray(sorted.size)
                    for (i in sorted.indices) laneOf[i] = if (i > 0 && sorted[i].overlapUs > 0) 1 - laneOf[i - 1] else 0
                    val usesTwo = laneOf.any { it == 1 }
                    val baseIndex = lanes.size
                    val laneCount = if (usesTwo) 2 else 1
                    val entries = Array(laneCount) { ArrayList<LaneEntry>() }
                    val cursor = LongArray(laneCount)
                    for (i in sorted.indices) {
                        val c = sorted[i]
                        val l = laneOf[i]
                        val nextOverlap = sorted.getOrNull(i + 1)?.overlapUs ?: 0L
                        if (c.startUs > cursor[l]) entries[l] += LaneEntry.Gap(c.startUs - cursor[l])
                        val asset = p.asset(c.assetId)!!
                        val tIn = c.transitionIn
                        entries[l] += LaneEntry.Item(
                            clip = c, asset = asset,
                            audioFadeInUs = maxOf(c.fadeInUs, c.overlapUs), audioFadeOutUs = maxOf(c.fadeOutUs, nextOverlap),
                            transitionIn = tIn, overlapOutUs = nextOverlap,
                            wipeReveal = i > 0 && tIn?.type == TransitionType.WIPE && laneOf[i] > laneOf[i - 1],
                            wipeErase = nextOverlap > 0 && sorted[i + 1].transitionIn?.type == TransitionType.WIPE && laneOf[i] > laneOf[i + 1],
                        )
                        cursor[l] = c.endUs
                        if (i > 0 && c.overlapUs > 0) spans += TransitionSpan(baseIndex + laneOf[i - 1], baseIndex + l, tIn!!.type, c.startUs, c.startUs + c.overlapUs)
                    }
                    for (l in 0 until laneCount) lanes += VideoLane(baseIndex + l, track.id, entries[l])
                }
                TrackKind.TEXT -> if (track.visible) overlayClips.addAll(track.sortedClips.filter { c -> c.type == ClipType.TEXT && c.text != null || c.type == ClipType.STICKER && c.assetOk(p) })
                TrackKind.AUDIO -> if (track.visible) {
                    val entries = ArrayList<LaneEntry>(); var cur = 0L
                    for (c in track.sortedClips.filter { it.assetOk(p) }) {
                        if (c.startUs > cur) entries += LaneEntry.Gap(c.startUs - cur)
                        entries += LaneEntry.Item(c, p.asset(c.assetId)!!, c.fadeInUs, c.fadeOutUs, null, 0)
                        cur = c.endUs
                    }
                    if (entries.isNotEmpty()) audio += AudioLane(track.id, entries)
                }
            }
        }
        if (lanes.size > MAX_VIDEO_LANES) warnings += "More than $MAX_VIDEO_LANES simultaneous video layers; only the first $MAX_VIDEO_LANES are rendered (device decoder limit)."
        val keptLanes = lanes.take(MAX_VIDEO_LANES)
        val missing = p.tracks.flatMap { it.clips }.count { it.assetId != null && it.type != ClipType.STICKER && it.type != ClipType.TEXT && !it.assetOk(p) }
        if (missing > 0) warnings += "$missing clip(s) reference missing media and are skipped."
        return RenderPlan(canvas, keptLanes, audio, spans.filter { it.outLane < MAX_VIDEO_LANES && it.inLane < MAX_VIDEO_LANES }, overlayClips, p.durationUs, warnings)
    }

    private fun Clip.assetOk(p: Project) = when (type) {
        ClipType.TEXT -> true
        else -> assetId != null && p.asset(assetId) != null
    }
}

/** Per-frame compositing parameters of a lane at a time, derived purely from the transition schedule. */
data class LaneFrame(val alpha: Float = 1f, val scaleX: Float = 1f, val scaleY: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f)

object TransitionMath {
    /**
     * Compositing parameters for [lane] at composition time [t]. Offsets are in background-frame NDC (-1..1 spans the canvas).
     * Lanes are drawn bottom → top, so which of the two clips is on top depends on lane order; the maths accounts for both.
     */
    fun laneFrame(spans: List<TransitionSpan>, lane: Int, t: Long): LaneFrame {
        val s = spans.firstOrNull { (it.outLane == lane || it.inLane == lane) && t >= it.startUs && t <= it.endUs } ?: return LaneFrame()
        val p = s.progress(t)
        val isIn = s.inLane == lane
        val onTop = if (isIn) s.inLane > s.outLane else s.outLane > s.inLane
        return when (s.type) {
            TransitionType.DISSOLVE -> if (onTop) LaneFrame(alpha = if (isIn) p else 1f - p) else LaneFrame()
            TransitionType.SLIDE_LEFT -> LaneFrame(offsetX = if (isIn) 2f * (1f - p) else -2f * p)
            TransitionType.SLIDE_RIGHT -> LaneFrame(offsetX = if (isIn) -2f * (1f - p) else 2f * p)
            TransitionType.ZOOM -> if (isIn) LaneFrame(alpha = if (onTop) p else 1f, scaleX = 0.4f + 0.6f * p, scaleY = 0.4f + 0.6f * p)
                                   else LaneFrame(alpha = if (onTop) 1f - p else 1f, scaleX = 1f + 0.6f * p, scaleY = 1f + 0.6f * p)
            // WIPE is rendered by the clip shader (mask), not by the compositor: both lanes stay at identity.
            else -> LaneFrame()
        }
    }
}
