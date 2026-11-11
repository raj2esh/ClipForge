package app.clipforge.core.timeline

import app.clipforge.core.common.newId
import app.clipforge.core.model.*
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure, immutable timeline editing. Every operation returns a new [Project]; invalid requests return the
 * receiver unchanged (see the `can*` predicates for UI enabling). Undo/redo lives in [EditHistory].
 */
object TimelineOps {
    val SPEED_PRESETS = listOf(0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
    const val MIN_SPEED = 0.1
    const val MAX_SPEED = 8.0

    // ---------- helpers ----------
    private fun Project.updateTrack(id: String, f: (Track) -> Track) = copy(tracks = tracks.map { if (it.id == id) f(it) else it })
    private fun Project.mapClip(clipId: String, f: (Clip) -> Clip): Project =
        copy(tracks = tracks.map { t -> if (t.clips.any { it.id == clipId }) t.copy(clips = t.clips.map { if (it.id == clipId) f(it) else it }) else t })

    private fun accepts(kind: TrackKind, type: ClipType) = when (kind) {
        TrackKind.VIDEO -> type == ClipType.VIDEO || type == ClipType.IMAGE
        TrackKind.AUDIO -> type == ClipType.AUDIO
        TrackKind.TEXT -> type == ClipType.TEXT || type == ClipType.STICKER
    }
    fun trackAccepts(track: Track, clip: Clip) = accepts(track.kind, clip.type)
    private fun Track.allowsOverlap() = kind == TrackKind.TEXT

    fun clampFades(c: Clip): Clip {
        val d = c.durationUs
        val fi = c.fadeInUs.coerceIn(0, d); val fo = c.fadeOutUs.coerceIn(0, (d - fi).coerceAtLeast(0))
        val ftb = c.fadeToBlackUs.coerceIn(0, d)
        return if (fi == c.fadeInUs && fo == c.fadeOutUs && ftb == c.fadeToBlackUs) c else c.copy(fadeInUs = fi, fadeOutUs = fo, fadeToBlackUs = ftb)
    }

    /** Longest allowed overlap transition between [prev] and [cur]: half of the shorter clip. */
    fun maxTransitionUs(prev: Clip, cur: Clip): Long = minOf(prev.durationUs, cur.durationUs) / 2

    /** Sort clips, drop transitions whose geometry no longer matches, and repair accidental overlaps. */
    fun normalize(p: Project): Project = p.copy(tracks = p.tracks.map { normalizeTrack(it) })

    private fun normalizeTrack(t: Track): Track {
        if (t.kind != TrackKind.VIDEO) return t.copy(clips = t.clips.sortedBy { it.startUs }.map { if (it.transitionIn?.type?.overlaps == true) it.copy(transitionIn = null) else it })
        val out = ArrayList<Clip>()
        var carry = 0L  // accumulated forward push after dropping a transition
        for (src in t.clips.sortedBy { it.startUs }) {
            var c = src.copy(startUs = src.startUs + carry)
            val prev = out.lastOrNull()
            val tr = c.transitionIn
            if (tr != null && tr.type.overlaps) {
                val ok = prev != null && tr.durationUs in 1..maxTransitionUs(prev, c) &&
                    abs((prev.endUs - c.startUs) - tr.durationUs) <= TOLERANCE_US
                if (!ok) {
                    c = c.copy(transitionIn = null)
                    if (prev != null && c.startUs < prev.endUs) { val push = prev.endUs - c.startUs; carry += push; c = c.copy(startUs = prev.endUs) }
                }
            } else if (prev != null && c.startUs < prev.endUs) {
                val push = prev.endUs - c.startUs; carry += push; c = c.copy(startUs = prev.endUs)
            }
            out += c
        }
        return t.copy(clips = out)
    }
    private const val TOLERANCE_US = 1500L

    /** Nearest non-overlapping start for a clip of [dur], preferring [desired]. */
    fun resolvePlacement(others: List<Clip>, dur: Long, desired: Long): Long {
        val want = desired.coerceAtLeast(0)
        fun free(s: Long) = others.none { s < it.endUs && s + dur > it.occupiedStartUs }
        val cands = ArrayList<Long>().apply {
            add(want); add(0)
            for (o in others) { add(o.endUs); add(o.occupiedStartUs - dur) }
        }.filter { it >= 0 && free(it) }
        return cands.minByOrNull { abs(it - want) } ?: others.maxOf { it.endUs }
    }

    // ---------- add / delete / duplicate ----------
    fun canAdd(p: Project, trackId: String, clip: Clip): Boolean {
        val t = p.track(trackId) ?: return false
        return !t.locked && accepts(t.kind, clip.type)
    }

    /** Adds [clip] to a track. If [atUs] is null the clip is appended at the end of the track. */
    fun addClip(p: Project, trackId: String, clip: Clip, atUs: Long? = null): Project {
        if (!canAdd(p, trackId, clip)) return p
        val t = p.track(trackId)!!
        val c0 = clip.copy(transitionIn = null)
        val start = if (t.allowsOverlap()) (atUs ?: 0L).coerceAtLeast(0) else resolvePlacement(t.clips, c0.durationUs, atUs ?: t.endUs)
        return normalize(p.updateTrack(trackId) { it.copy(clips = it.clips + c0.copy(startUs = start)) })
    }

    fun deleteClip(p: Project, clipId: String, ripple: Boolean = false): Project {
        val t = p.trackOf(clipId) ?: return p
        if (t.locked) return p
        val c = t.clips.first { it.id == clipId }
        val rest = t.clips.filter { it.id != clipId }
        val shifted = if (ripple && !t.allowsOverlap()) {
            val shift = c.endUs - c.occupiedStartUs
            rest.map { if (it.startUs >= c.startUs) it.copy(startUs = it.startUs - shift) else it }
        } else rest
        return normalize(p.updateTrack(t.id) { it.copy(clips = shifted) })
    }

    fun duplicateClip(p: Project, clipId: String): Project {
        val t = p.trackOf(clipId) ?: return p
        if (t.locked) return p
        val c = t.clips.first { it.id == clipId }
        val copy = c.copy(id = newId("c"), transitionIn = null)
        val start = if (t.allowsOverlap()) c.endUs else resolvePlacement(t.clips, c.durationUs, c.endUs)
        return normalize(p.updateTrack(t.id) { it.copy(clips = it.clips + copy.copy(startUs = start)) })
    }

    // ---------- move / reorder ----------
    fun moveClip(p: Project, clipId: String, newStartUs: Long, toTrackId: String? = null): Project {
        val from = p.trackOf(clipId) ?: return p
        val c = from.clips.first { it.id == clipId }
        val to = p.track(toTrackId ?: from.id) ?: return p
        if (from.locked || to.locked || !accepts(to.kind, c.type)) return p
        val moved = c.copy(transitionIn = null)
        val others = to.clips.filter { it.id != clipId }
        val start = if (to.allowsOverlap()) newStartUs.coerceAtLeast(0) else resolvePlacement(others, moved.durationUs, newStartUs)
        val placed = moved.copy(startUs = start)
        val q = if (from.id == to.id) p.updateTrack(to.id) { it.copy(clips = others + placed) }
        else p.updateTrack(from.id) { it.copy(clips = it.clips.filter { x -> x.id != clipId }) }.updateTrack(to.id) { it.copy(clips = others + placed) }
        return normalize(q)
    }

    /** Moves a clip to [newIndex] in its track order, then repacks the track gaplessly from its first start. */
    fun reorder(p: Project, clipId: String, newIndex: Int): Project {
        val t = p.trackOf(clipId) ?: return p
        if (t.locked || t.allowsOverlap()) return p
        val sorted = t.sortedClips.toMutableList()
        val i = sorted.indexOfFirst { it.id == clipId }
        val c = sorted.removeAt(i)
        sorted.add(newIndex.coerceIn(0, sorted.size), c)
        var cursor = t.sortedClips.first().startUs
        val packed = sorted.map { x -> x.copy(transitionIn = null, startUs = cursor).also { cursor += it.durationUs } }
        return normalize(p.updateTrack(t.id) { it.copy(clips = packed) })
    }

    // ---------- trim / split ----------
    private fun lowerBound(t: Track, c: Clip): Long =
        if (t.allowsOverlap()) 0L else t.clips.filter { it.id != c.id && it.endUs <= c.startUs + c.overlapUs }.maxOfOrNull { it.endUs } ?: 0L
    private fun upperBound(t: Track, c: Clip): Long =
        if (t.allowsOverlap()) Long.MAX_VALUE else t.clips.filter { it.id != c.id && it.occupiedStartUs >= c.endUs - TOLERANCE_US && it.startUs >= c.startUs }.minOfOrNull { it.occupiedStartUs } ?: Long.MAX_VALUE

    fun trimStart(p: Project, clipId: String, newStartUs: Long): Project {
        val t = p.trackOf(clipId) ?: return p
        if (t.locked) return p
        val c = t.clips.first { it.id == clipId }
        val asset = p.asset(c.assetId)
        val minStart = lowerBound(t, c)
        var start = newStartUs.coerceIn(minStart, maxOf(minStart, c.endUs - MIN_CLIP_US))
        val res = if (c.type == ClipType.VIDEO || c.type == ClipType.AUDIO) {
            val srcDelta = ((start - c.startUs) * c.speed).roundToLong()
            val newIn = (c.sourceInUs + srcDelta).coerceIn(0L, maxOf(0L, c.sourceOutUs - (MIN_CLIP_US * c.speed).roundToLong()))
            val realDelta = ((newIn - c.sourceInUs) / c.speed).roundToLong()
            start = c.startUs + realDelta
            c.copy(startUs = start, sourceInUs = newIn, transitionIn = null)
        } else {
            val dSrc = ((start - c.startUs) * c.speed).roundToLong()
            c.copy(startUs = start, sourceOutUs = (c.sourceOutUs - dSrc), transitionIn = null)
        }
        return normalize(p.updateTrack(t.id) { it.copy(clips = it.clips.map { x -> if (x.id == clipId) clampFades(res) else x }) })
    }

    fun trimEnd(p: Project, clipId: String, newEndUs: Long): Project {
        val t = p.trackOf(clipId) ?: return p
        if (t.locked) return p
        val c = t.clips.first { it.id == clipId }
        val asset = p.asset(c.assetId)
        val maxByNeighbour = upperBound(t, c)
        var end = newEndUs.coerceIn(c.startUs + MIN_CLIP_US, maxByNeighbour.coerceAtLeast(c.startUs + MIN_CLIP_US))
        var out = c.sourceInUs + ((end - c.startUs) * c.speed).roundToLong()
        if ((c.type == ClipType.VIDEO || c.type == ClipType.AUDIO) && asset != null && asset.durationUs > 0) out = out.coerceAtMost(asset.durationUs)
        out = out.coerceAtLeast(c.sourceInUs + (MIN_CLIP_US * c.speed).roundToLong())
        return normalize(p.updateTrack(t.id) { it.copy(clips = it.clips.map { x -> if (x.id == clipId) clampFades(c.copy(sourceOutUs = out)) else x }) })
    }

    fun canSplit(p: Project, clipId: String, atUs: Long): Boolean {
        val t = p.trackOf(clipId) ?: return false
        val c = p.clip(clipId) ?: return false
        return !t.locked && atUs - c.startUs >= MIN_CLIP_US && c.endUs - atUs >= MIN_CLIP_US
    }

    fun splitClip(p: Project, clipId: String, atUs: Long): Project {
        if (!canSplit(p, clipId, atUs)) return p
        val t = p.trackOf(clipId)!!
        val c = p.clip(clipId)!!
        val splitSrc = c.sourceInUs + ((atUs - c.startUs) * c.speed).roundToLong()
        val left = clampFades(c.copy(sourceOutUs = splitSrc, fadeOutUs = 0, fadeToBlackUs = 0))
        val right = clampFades(c.copy(id = newId("c"), startUs = left.endUs, sourceInUs = splitSrc, transitionIn = null, fadeInUs = 0))
        return normalize(p.updateTrack(t.id) { it.copy(clips = it.clips.flatMap { x -> if (x.id == clipId) listOf(left, right) else listOf(x) }) })
    }

    // ---------- speed ----------
    fun setSpeed(p: Project, clipId: String, speed: Double): Project {
        val t = p.trackOf(clipId) ?: return p
        val c = t.clips.first { it.id == clipId }
        if (t.locked || !c.isTimeStretchable) return p
        val s = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        val nc = clampFades(c.copy(speed = s))
        val delta = nc.endUs - c.endUs
        val shifted = t.clips.map {
            when {
                it.id == clipId -> nc
                !t.allowsOverlap() && it.startUs >= c.endUs - TOLERANCE_US && it.startUs >= c.startUs -> it.copy(startUs = (it.startUs + delta).coerceAtLeast(0))
                else -> it
            }
        }
        return normalize(p.updateTrack(t.id) { it.copy(clips = shifted) })
    }

    // ---------- transitions ----------
    fun previousClip(t: Track, c: Clip): Clip? = t.sortedClips.lastOrNull { it.id != c.id && it.startUs < c.startUs }

    /** Why a transition can't be applied, or null if it can. Shown to the user instead of silently ignoring it. */
    fun transitionBlocker(p: Project, clipId: String, type: TransitionType): String? {
        val t = p.trackOf(clipId) ?: return "Clip not found"
        val c = p.clip(clipId)!!
        if (t.kind != TrackKind.VIDEO) return "Transitions apply to video-track clips only"
        if (t.locked) return "Track is locked"
        if (type == TransitionType.CUT || type == TransitionType.FADE_FROM_BLACK || type == TransitionType.FADE_TO_BLACK) return null
        val prev = previousClip(t, c) ?: return "Needs a clip before this one on the same track"
        val gap = c.startUs + c.overlapUs - prev.endUs
        if (abs(gap) > TOLERANCE_US) return "The clips must touch (gap of ${gap / 1000} ms) – use Reorder or drag them together"
        if (maxTransitionUs(prev, c) < 100_000) return "Clips are too short for a transition"
        return null
    }

    fun setTransition(p: Project, clipId: String, tr: Transition?): Project {
        val t = p.trackOf(clipId) ?: return p
        val c = t.clips.first { it.id == clipId }
        if (tr == null || tr.type == TransitionType.CUT) return removeStartTransition(p, t, c)
        if (transitionBlocker(p, clipId, tr.type) != null) return p
        if (tr.type == TransitionType.FADE_TO_BLACK) return p.mapClip(clipId) { clampFades(it.copy(fadeToBlackUs = tr.durationUs)) }
        if (!tr.type.overlaps) {
            val base = if (c.overlapUs > 0) removeStartTransition(p, t, c) else p   // drop any overlap first so no overlap is left behind
            return base.mapClip(clipId) { it.copy(transitionIn = Transition(tr.type, tr.durationUs.coerceAtMost(it.durationUs / 2).coerceAtLeast(1))) }
        }
        val prev = previousClip(t, c)!!
        val d = tr.durationUs.coerceIn(100_000, maxTransitionUs(prev, c))
        val old = c.overlapUs
        val shift = d - old
        val shifted = t.clips.map {
            when {
                it.id == clipId -> it.copy(startUs = it.startUs - shift, transitionIn = Transition(tr.type, d))
                it.startUs > c.startUs -> it.copy(startUs = it.startUs - shift)
                else -> it
            }
        }
        return normalize(p.updateTrack(t.id) { it.copy(clips = shifted) })
    }

    fun clearFadeToBlack(p: Project, clipId: String) = p.mapClip(clipId) { it.copy(fadeToBlackUs = 0) }

    private fun removeStartTransition(p: Project, t: Track, c: Clip): Project {
        val ov = c.overlapUs
        val shifted = t.clips.map {
            when {
                it.id == c.id -> it.copy(transitionIn = null, startUs = it.startUs + ov)
                ov > 0 && it.startUs > c.startUs -> it.copy(startUs = it.startUs + ov)
                else -> it
            }
        }
        return normalize(p.updateTrack(t.id) { it.copy(clips = shifted) })
    }

    // ---------- property edits (no timing effect) ----------
    fun updateClip(p: Project, clipId: String, f: (Clip) -> Clip): Project = p.mapClip(clipId) { clampFades(f(it)) }

    // ---------- tracks ----------
    fun addTrack(p: Project, kind: TrackKind): Project {
        val n = p.tracks.count { it.kind == kind } + 1
        val name = when (kind) { TrackKind.VIDEO -> "Video $n"; TrackKind.AUDIO -> "Audio $n"; TrackKind.TEXT -> "Overlay $n" }
        val newT = Track(newId("t"), kind, name)
        // video tracks stack above existing video tracks; audio/text appended
        return p.copy(tracks = p.tracks + newT)
    }

    fun setTrackVisible(p: Project, trackId: String, visible: Boolean) = p.updateTrack(trackId) { it.copy(visible = visible) }
    fun setTrackLocked(p: Project, trackId: String, locked: Boolean) = p.updateTrack(trackId) { it.copy(locked = locked) }
    fun removeEmptyTrack(p: Project, trackId: String): Project {
        val t = p.track(trackId) ?: return p
        if (t.clips.isNotEmpty() || p.tracks.count { it.kind == t.kind } <= 1) return p
        return p.copy(tracks = p.tracks.filter { it.id != trackId })
    }

    // ---------- queries ----------
    fun snapPoints(p: Project, excludeClipId: String?, playheadUs: Long): List<Long> {
        val pts = ArrayList<Long>(); pts += 0L; pts += playheadUs
        for (t in p.tracks) for (c in t.clips) if (c.id != excludeClipId) { pts += c.startUs; pts += c.endUs }
        return pts
    }

    /** Clip at [timeUs] on the topmost track where one exists (video tracks first). */
    fun clipsAt(p: Project, timeUs: Long): List<Clip> = p.tracks.flatMap { it.clips }.filter { it.contains(timeUs) }

    // ---------- time mapping ----------
    fun timelineToSource(c: Clip, timelineUs: Long): Long = c.sourceInUs + ((timelineUs - c.startUs) * c.speed).roundToLong()
    fun sourceToTimeline(c: Clip, sourceUs: Long): Long = c.startUs + ((sourceUs - c.sourceInUs) / c.speed).roundToLong()
}
