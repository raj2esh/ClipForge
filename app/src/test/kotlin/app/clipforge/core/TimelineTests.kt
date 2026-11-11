package app.clipforge.core

import app.clipforge.core.model.*
import app.clipforge.core.timeline.*
import kotlin.test.*

private fun asset(id: String, durS: Double, kind: MediaKind = MediaKind.VIDEO) =
    MediaAsset(id, kind, "content://$id", id, durationUs = (durS * US_PER_SEC).toLong(), width = 1280, height = 720, hasAudio = true)

private fun vclip(id: String, start: Double, durS: Double, assetId: String = "a1", inS: Double = 0.0) =
    Clip(id, ClipType.VIDEO, assetId, (start * US_PER_SEC).toLong(), (inS * US_PER_SEC).toLong(), ((inS + durS) * US_PER_SEC).toLong())

private fun proj(vararg clips: Clip, extra: List<Track> = emptyList()) = Project(
    id = "p", name = "t", createdAt = 0, modifiedAt = 0,
    assets = listOf(asset("a1", 60.0), asset("m1", 30.0, MediaKind.AUDIO)),
    tracks = listOf(Track("v1", TrackKind.VIDEO, "V1", clips = clips.toList()), Track("a1t", TrackKind.AUDIO, "A1"), Track("t1", TrackKind.TEXT, "T1")) + extra,
)
private const val S = US_PER_SEC

class ViewportTests {
    @Test fun roundTripsTimeAndPixels() {
        val v = Viewport(startUs = 2_500_000, usPerPx = 8_000.0)
        for (t in listOf(2_500_000L, 3_000_000L, 17_123_456L)) assertTrue(kotlin.math.abs(v.pxToTime(v.timeToPx(t)) - t) <= 8_000)
        assertEquals(2_500_000L, v.pxToTime(0f))
        assertEquals(0f, v.timeToPx(2_500_000))
    }
    @Test fun zoomKeepsAnchorTimeFixed() {
        var v = Viewport(1_000_000, 10_000.0)
        val anchor = 300f
        val t0 = v.pxToTime(anchor)
        repeat(20) { v = v.zoomAround(anchor, 1.1f) }
        assertTrue(kotlin.math.abs(v.pxToTime(anchor) - t0) < 2_000, "anchor drift ${v.pxToTime(anchor) - t0}")
        repeat(40) { v = v.zoomAround(anchor, 1 / 1.1f) }
        assertTrue(kotlin.math.abs(v.pxToTime(anchor) - t0) < 5_000)
    }
    @Test fun zoomIsClamped() {
        var v = Viewport()
        repeat(200) { v = v.zoomAround(0f, 2f) }
        assertEquals(Viewport.MIN_US_PER_PX, v.usPerPx)
        repeat(200) { v = v.zoomAround(0f, 0.5f) }
        assertEquals(Viewport.MAX_US_PER_PX, v.usPerPx)
    }
    @Test fun noPrecisionLossAcrossManyZoomCycles() {
        var v = Viewport(5_000_000, 20_000.0)
        val t0 = v.pxToTime(400f)
        repeat(1000) { v = v.zoomAround(400f, 1.07f); v = v.zoomAround(400f, 1 / 1.07f) }
        assertTrue(kotlin.math.abs(v.pxToTime(400f) - t0) < 1_000)
    }
    @Test fun scrollClampsToRange() {
        val v = Viewport(0, 10_000.0).scrollByPx(-500f, 5_000_000)
        assertEquals(0L, v.startUs)
        assertEquals(5_000_000L, Viewport(0, 10_000.0).scrollByPx(1e6f, 5_000_000).startUs)
    }
    @Test fun snapToNearestWithinThreshold() {
        assertEquals(1_000_000L, snapTime(1_030_000, listOf(0, 1_000_000, 2_000_000), 50_000))
        assertEquals(1_200_000L, snapTime(1_200_000, listOf(0, 1_000_000), 50_000))
    }
}

class ClipMathTests {
    @Test fun durationUsesSpeed() {
        val c = vclip("c", 0.0, 10.0).copy(speed = 2.0)
        assertEquals(5 * S, c.durationUs)
        assertEquals(20 * S, vclip("c", 0.0, 10.0).copy(speed = 0.5).durationUs)
    }
    @Test fun timelineSourceMappingRoundTrips() {
        val c = vclip("c", 4.0, 10.0, inS = 3.0).copy(speed = 1.5)
        val tl = 7 * S
        val src = TimelineOps.timelineToSource(c, tl)
        assertEquals(3 * S + (3 * S * 1.5).toLong(), src)
        assertTrue(kotlin.math.abs(TimelineOps.sourceToTimeline(c, src) - tl) <= 1)
    }
    @Test fun audioClipPositionMapping() {
        val a = Clip("m", ClipType.AUDIO, "m1", 5 * S, 2 * S, 12 * S)
        assertEquals(2 * S, TimelineOps.timelineToSource(a, 5 * S))
        assertEquals(7 * S, TimelineOps.timelineToSource(a, 10 * S))
    }
    @Test fun aspectRatioOutputSizes() {
        assertEquals(OutputSize(1920, 1080), OutputSize.of(AspectRatio.R16_9, 1080))
        assertEquals(OutputSize(1080, 1920), OutputSize.of(AspectRatio.R9_16, 1080))
        assertEquals(OutputSize(1080, 1080), OutputSize.of(AspectRatio.R1_1, 1080))
        assertEquals(OutputSize(1080, 1350), OutputSize.of(AspectRatio.R4_5, 1080))
        assertEquals(OutputSize(1440, 1080), OutputSize.of(AspectRatio.R4_3, 1080))
        assertEquals(OutputSize(1280, 720), OutputSize.of(AspectRatio.R16_9, 720))
        val c = OutputSize.of(AspectRatio.custom(21, 9), 720)
        assertTrue(c.width % 2 == 0 && c.height % 2 == 0 && c.width > c.height)
    }
    @Test fun formatTime() {
        assertEquals("01:05.3", app.clipforge.core.common.formatTime(65_300_000))
        assertEquals("1:01:05.0", app.clipforge.core.common.formatTime(3_665_000_000))
    }
}

class EditingTests {
    @Test fun splitPreservesTotalDurationAndSourceContinuity() {
        val p = proj(vclip("c1", 0.0, 10.0, inS = 2.0))
        val q = TimelineOps.splitClip(p, "c1", 4 * S)
        val clips = q.track("v1")!!.sortedClips
        assertEquals(2, clips.size)
        assertEquals(clips[0].sourceOutUs, clips[1].sourceInUs)
        assertEquals(clips[0].endUs, clips[1].startUs)
        assertEquals(p.durationUs, q.durationUs)
        assertEquals(4 * S, clips[0].durationUs)
        assertNotEquals(clips[0].id, clips[1].id)
    }
    @Test fun splitWithSpeedMapsSourceCorrectly() {
        val p = proj(vclip("c1", 0.0, 10.0).copy(speed = 2.0))   // 5 s on timeline
        val q = TimelineOps.splitClip(p, "c1", 2 * S)
        val (a, b) = q.track("v1")!!.sortedClips
        assertEquals(4 * S, a.sourceOutUs)           // 2 s timeline * 2x
        assertEquals(4 * S, b.sourceInUs)
        assertTrue(kotlin.math.abs(q.durationUs - 5 * S) <= 1)
    }
    @Test fun splitTooCloseToEdgesIsRejected() {
        val p = proj(vclip("c1", 0.0, 10.0))
        assertSame(p, TimelineOps.splitClip(p, "c1", 50_000))
        assertSame(p, TimelineOps.splitClip(p, "c1", 10 * S - 10_000))
        assertSame(p, TimelineOps.splitClip(p, "c1", 11 * S))
    }
    @Test fun trimStartAdvancesSourceAndKeepsEnd() {
        val p = proj(vclip("c1", 2.0, 10.0, inS = 1.0))
        val q = TimelineOps.trimStart(p, "c1", 5 * S)
        val c = q.clip("c1")!!
        assertEquals(4 * S, c.sourceInUs)
        assertEquals(5 * S, c.startUs)
        assertEquals(12 * S, c.endUs)
    }
    @Test fun trimStartCannotGoBeforeSourceStart() {
        val p = proj(vclip("c1", 3.0, 10.0, inS = 0.0))
        val c = TimelineOps.trimStart(p, "c1", 0).clip("c1")!!
        assertEquals(0L, c.sourceInUs)
        assertEquals(3 * S, c.startUs)
    }
    @Test fun trimEndClampedToAssetLength() {
        val p = proj(vclip("c1", 0.0, 10.0))
        val c = TimelineOps.trimEnd(p, "c1", 500 * S).clip("c1")!!
        assertEquals(60 * S, c.sourceOutUs)
        assertEquals(5 * S, TimelineOps.trimEnd(p, "c1", 5 * S).clip("c1")!!.endUs)
    }
    @Test fun trimEndRespectsNeighbour() {
        val p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 6.0, 3.0))
        assertEquals(6 * S, TimelineOps.trimEnd(p, "c1", 20 * S).clip("c1")!!.endUs)
    }
    @Test fun minimumClipLengthEnforced() {
        val p = proj(vclip("c1", 0.0, 5.0))
        assertEquals(MIN_CLIP_US, TimelineOps.trimEnd(p, "c1", 1).clip("c1")!!.durationUs)
    }
    @Test fun imageClipTrimExtendsFreely() {
        val img = Clip("i", ClipType.IMAGE, "a1", 0, 0, 4 * S)
        val p = proj(img)
        assertEquals(9 * S, TimelineOps.trimEnd(p, "i", 9 * S).clip("i")!!.durationUs)
    }
    @Test fun appendPlacesAtTrackEnd() {
        val p = proj(vclip("c1", 0.0, 5.0))
        val q = TimelineOps.addClip(p, "v1", vclip("c2", 0.0, 3.0))
        assertEquals(5 * S, q.clip("c2")!!.startUs)
    }
    @Test fun moveResolvesOverlapToNearestFreeSlot() {
        val p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 5.0), vclip("c3", 20.0, 2.0))
        val q = TimelineOps.moveClip(p, "c3", 3 * S)       // would overlap c1/c2
        val c = q.clip("c3")!!
        val others = q.track("v1")!!.clips.filter { it.id != "c3" }
        assertTrue(others.none { c.startUs < it.endUs && c.endUs > it.startUs }, "overlap at ${c.startUs}")
    }
    @Test fun moveIntoTextTrackRejectedForVideoClips() {
        val p = proj(vclip("c1", 0.0, 5.0))
        assertSame(p, TimelineOps.moveClip(p, "c1", 0, "t1"))
    }
    @Test fun lockedTrackRejectsEdits() {
        val p = TimelineOps.setTrackLocked(proj(vclip("c1", 0.0, 5.0)), "v1", true)
        assertSame(p, TimelineOps.splitClip(p, "c1", 2 * S))
        assertSame(p, TimelineOps.deleteClip(p, "c1"))
        assertSame(p, TimelineOps.moveClip(p, "c1", 3 * S))
        assertSame(p, TimelineOps.trimEnd(p, "c1", 2 * S))
    }
    @Test fun reorderRepacksGaplessly() {
        val p = proj(vclip("c1", 0.0, 2.0), vclip("c2", 2.0, 3.0), vclip("c3", 5.0, 4.0))
        val q = TimelineOps.reorder(p, "c3", 0)
        val cl = q.track("v1")!!.sortedClips
        assertEquals(listOf("c3", "c1", "c2"), cl.map { it.id })
        assertEquals(0L, cl[0].startUs); assertEquals(cl[0].endUs, cl[1].startUs); assertEquals(cl[1].endUs, cl[2].startUs)
        assertEquals(9 * S, q.durationUs)
    }
    @Test fun rippleDeleteClosesGap() {
        val p = proj(vclip("c1", 0.0, 2.0), vclip("c2", 2.0, 3.0), vclip("c3", 5.0, 4.0))
        val q = TimelineOps.deleteClip(p, "c2", ripple = true)
        assertEquals(2 * S, q.clip("c3")!!.startUs)
        assertEquals(1, TimelineOps.deleteClip(p, "c2", false).track("v1")!!.clips.count { it.startUs == 5 * S })
    }
    @Test fun duplicateGoesToNextFreeSlot() {
        val p = proj(vclip("c1", 0.0, 2.0), vclip("c2", 2.0, 3.0))
        val q = TimelineOps.duplicateClip(p, "c1")
        assertEquals(3, q.track("v1")!!.clips.size)
        val copy = q.track("v1")!!.clips.first { it.id != "c1" && it.id != "c2" }
        assertEquals(5 * S, copy.startUs)
    }
    @Test fun speedChangeRipplesLaterClips() {
        val p = proj(vclip("c1", 0.0, 4.0), vclip("c2", 4.0, 2.0))
        val q = TimelineOps.setSpeed(p, "c1", 2.0)
        assertEquals(2 * S, q.clip("c1")!!.durationUs)
        assertEquals(2 * S, q.clip("c2")!!.startUs)
        val slow = TimelineOps.setSpeed(p, "c1", 0.5)
        assertEquals(8 * S, slow.clip("c1")!!.durationUs); assertEquals(8 * S, slow.clip("c2")!!.startUs)
    }
    @Test fun speedIsClampedAndOnlyForMedia() {
        val p = proj(vclip("c1", 0.0, 4.0))
        assertEquals(TimelineOps.MAX_SPEED, TimelineOps.setSpeed(p, "c1", 99.0).clip("c1")!!.speed)
        val txt = Clip("t", ClipType.TEXT, null, 0, 0, 3 * S, text = TextLayer())
        val pt = proj().let { TimelineOps.addClip(it, "t1", txt) }
        assertSame(pt, TimelineOps.setSpeed(pt, "t", 2.0))
    }
    @Test fun fadesClampedToClipLength() {
        val p = proj(vclip("c1", 0.0, 2.0))
        val c = TimelineOps.updateClip(p, "c1") { it.copy(fadeInUs = 5 * S, fadeOutUs = 5 * S) }.clip("c1")!!
        assertTrue(c.fadeInUs + c.fadeOutUs <= c.durationUs)
    }
    @Test fun textTracksAllowOverlap() {
        var p = proj()
        p = TimelineOps.addClip(p, "t1", Clip("x1", ClipType.TEXT, null, 0, 0, 3 * S, text = TextLayer()), 0)
        p = TimelineOps.addClip(p, "t1", Clip("x2", ClipType.TEXT, null, 0, 0, 3 * S, text = TextLayer()), S)
        assertEquals(S, p.clip("x2")!!.startUs)
    }
    @Test fun audioTrackAcceptsOnlyAudio() {
        val p = proj()
        assertFalse(TimelineOps.canAdd(p, "a1t", vclip("c", 0.0, 1.0)))
        assertTrue(TimelineOps.canAdd(p, "a1t", Clip("m", ClipType.AUDIO, "m1", 0, 0, 10 * S)))
    }
    @Test fun splitAudioClip() {
        var p = proj()
        p = TimelineOps.addClip(p, "a1t", Clip("m", ClipType.AUDIO, "m1", 2 * S, 0, 10 * S), 2 * S)
        val q = TimelineOps.splitClip(p, "m", 6 * S)
        assertEquals(2, q.track("a1t")!!.clips.size)
        assertEquals(4 * S, q.track("a1t")!!.sortedClips[0].sourceOutUs)
    }
}

class TransitionTests {
    @Test fun overlapTransitionShortensTimelineByItsDuration() {
        val p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 5.0))
        val q = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, 1 * S))
        assertEquals(4 * S, q.clip("c2")!!.startUs)
        assertEquals(9 * S, q.durationUs)
        assertEquals(1 * S, q.clip("c2")!!.overlapUs)
    }
    @Test fun changingAndRemovingTransitionRestoresTiming() {
        val p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 5.0), vclip("c3", 10.0, 5.0))
        var q = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, 1 * S))
        assertEquals(9 * S, q.clip("c3")!!.startUs)           // c3 rippled left
        q = TimelineOps.setTransition(q, "c2", Transition(TransitionType.SLIDE_LEFT, 2 * S))
        assertEquals(3 * S, q.clip("c2")!!.startUs); assertEquals(8 * S, q.clip("c3")!!.startUs)
        q = TimelineOps.setTransition(q, "c2", null)
        assertEquals(5 * S, q.clip("c2")!!.startUs); assertEquals(10 * S, q.clip("c3")!!.startUs)
        assertNull(q.clip("c2")!!.transitionIn)
    }
    @Test fun transitionNeedsPreviousAdjacentClip() {
        val first = proj(vclip("c1", 0.0, 5.0))
        assertNotNull(TimelineOps.transitionBlocker(first, "c1", TransitionType.DISSOLVE))
        assertSame(first, TimelineOps.setTransition(first, "c1", Transition(TransitionType.DISSOLVE, S)))
        val gap = proj(vclip("c1", 0.0, 5.0), vclip("c2", 8.0, 5.0))
        assertNotNull(TimelineOps.transitionBlocker(gap, "c2", TransitionType.WIPE))
        assertSame(gap, TimelineOps.setTransition(gap, "c2", Transition(TransitionType.WIPE, S)))
    }
    @Test fun transitionDurationClampedToHalfShorterClip() {
        val p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 1.0))
        val q = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, 4 * S))
        assertEquals(500_000L, q.clip("c2")!!.transitionIn!!.durationUs)
    }
    @Test fun fadeTransitionsDoNotRipple() {
        val p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 5.0))
        val q = TimelineOps.setTransition(p, "c2", Transition(TransitionType.FADE_FROM_BLACK, S))
        assertEquals(5 * S, q.clip("c2")!!.startUs); assertEquals(10 * S, q.durationUs)
        val r = TimelineOps.setTransition(q, "c1", Transition(TransitionType.FADE_TO_BLACK, S))
        assertEquals(S, r.clip("c1")!!.fadeToBlackUs)
    }
    @Test fun movingAClipBreaksItsTransitionAndRepairsOverlap() {
        var p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 5.0))
        p = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, S))
        val q = TimelineOps.moveClip(p, "c1", 30 * S)
        assertNull(q.clip("c2")!!.transitionIn)
        val q2 = TimelineOps.deleteClip(p, "c1")
        assertNull(q2.clip("c2")!!.transitionIn)
    }
    @Test fun deletingMiddleClipDropsTransitionAndNoOverlapRemains() {
        var p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 5.0), vclip("c3", 10.0, 5.0))
        p = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, S))
        p = TimelineOps.setTransition(p, "c3", Transition(TransitionType.ZOOM, S))
        val q = TimelineOps.deleteClip(p, "c2", ripple = true)
        val cl = q.track("v1")!!.sortedClips
        for (i in 1 until cl.size) assertTrue(cl[i].occupiedStartUs >= cl[i - 1].endUs - 1500, "overlap after delete")
    }
    @Test fun splitOfClipWithTransitionKeepsTransitionOnFirstHalfOnly() {
        var p = proj(vclip("c1", 0.0, 5.0), vclip("c2", 5.0, 6.0))
        p = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, S))
        val q = TimelineOps.splitClip(p, "c2", 8 * S)
        val cl = q.track("v1")!!.sortedClips
        assertEquals(3, cl.size)
        assertNotNull(cl[1].transitionIn); assertNull(cl[2].transitionIn)
    }
}

class HistoryTests {
    @Test fun undoRedoRoundTrip() {
        val h = EditHistory()
        val p0 = proj(vclip("c1", 0.0, 10.0))
        val p1 = TimelineOps.splitClip(p0, "c1", 3 * S)
        h.record("Split", p0, p1)
        assertTrue(h.canUndo && !h.canRedo)
        assertEquals(p0, h.undo()); assertTrue(h.canRedo)
        assertEquals(p1, h.redo())
    }
    @Test fun newEditClearsRedo() {
        val h = EditHistory(); val p0 = proj(vclip("c1", 0.0, 10.0))
        val p1 = TimelineOps.splitClip(p0, "c1", 3 * S); h.record("a", p0, p1); h.undo()
        h.record("b", p0, TimelineOps.deleteClip(p0, "c1"))
        assertFalse(h.canRedo)
    }
    @Test fun gestureCoalescingMakesOneUndoStep() {
        val h = EditHistory(); val p0 = proj(vclip("c1", 0.0, 10.0)); var cur = p0
        repeat(20) { i -> val n = TimelineOps.moveClip(cur, "c1", (i + 1) * 100_000L); h.record("Move", cur, n, "drag"); cur = n }
        assertEquals(p0, h.undo()); assertFalse(h.canUndo)
    }
    @Test fun noOpEditsAreNotRecorded() {
        val h = EditHistory(); val p = proj(vclip("c1", 0.0, 1.0)); h.record("x", p, p); assertFalse(h.canUndo)
    }
    @Test fun historyIsBounded() {
        val h = EditHistory(limit = 5); var p = proj(vclip("c1", 0.0, 100.0))
        repeat(20) { i -> val n = TimelineOps.updateClip(p, "c1") { it.copy(volume = i / 20f) }; h.record("v", p, n); p = n }
        var n = 0; while (h.undo() != null) n++
        assertEquals(5, n)
    }
    @Test fun randomisedEditsNeverProduceOverlapsOrNegativeTimes() {
        val rnd = java.util.Random(7)
        var p = proj(vclip("c1", 0.0, 10.0), vclip("c2", 10.0, 6.0), vclip("c3", 16.0, 8.0))
        repeat(3000) {
            val ids = p.track("v1")!!.clips.map { it.id }
            val id = ids[rnd.nextInt(ids.size)]
            val op = rnd.nextInt(8); val before = p
            p = when (op) {
                0 -> TimelineOps.splitClip(p, id, p.clip(id)!!.startUs + rnd.nextInt(5_000_000))
                1 -> TimelineOps.moveClip(p, id, rnd.nextInt(60_000_000).toLong())
                2 -> if (ids.size > 2) TimelineOps.deleteClip(p, id, rnd.nextBoolean()) else p
                3 -> TimelineOps.trimStart(p, id, p.clip(id)!!.startUs + rnd.nextInt(3_000_000) - 1_000_000)
                4 -> TimelineOps.trimEnd(p, id, p.clip(id)!!.endUs + rnd.nextInt(3_000_000) - 1_500_000)
                5 -> TimelineOps.setTransition(p, id, Transition(TransitionType.values()[rnd.nextInt(8)], (rnd.nextInt(20) * 100_000L)))
                6 -> TimelineOps.setSpeed(p, id, TimelineOps.SPEED_PRESETS[rnd.nextInt(7)])
                else -> if (ids.size < 12) TimelineOps.duplicateClip(p, id) else p
            }
            val cl = p.track("v1")!!.sortedClips
            for (i in cl.indices) {
                assertTrue(cl[i].startUs >= 0 && cl[i].durationUs >= 1)
                if (i > 0) assertTrue(cl[i].occupiedStartUs >= cl[i - 1].endUs - 1500, "op=$op on $id; before=" + before.track("v1")!!.sortedClips.map { "${it.id.take(4)}[${it.startUs}-${it.endUs} ov=${it.overlapUs}]" } + " after=" + cl.map { "${it.id.take(4)}[${it.startUs}-${it.endUs} ov=${it.overlapUs}]" })
            }
        }
    }
}

class ExportValidationTests {
    private val caps = EncoderCaps(3840, 2160, 60, hevc = true)
    @Test fun acceptsSupportedConfig() = assertTrue(ExportValidator.validate(ExportSettings(), AspectRatio.R16_9, caps).ok)
    @Test fun proposesLowerResolutionWhenTooLarge() {
        val c = ExportValidator.validate(ExportSettings(shortSide = 2160), AspectRatio.R16_9, EncoderCaps(1920, 1088, 30, true))
        assertFalse(c.ok); assertEquals(1080, c.suggested!!.shortSide)
    }
    @Test fun portraitUsesRotatedLimits() = assertTrue(ExportValidator.validate(ExportSettings(shortSide = 1080), AspectRatio.R9_16, EncoderCaps(1920, 1088, 30, true)).ok)
    @Test fun fallsBackFromHevcAndHighFps() {
        val c = ExportValidator.validate(ExportSettings(codec = VideoCodec.H265, fps = 60), AspectRatio.R16_9, EncoderCaps(1920, 1080, 30, false))
        assertEquals(VideoCodec.H264, c.suggested!!.codec); assertEquals(30, c.suggested!!.fps); assertEquals(2, c.issues.size)
    }
    @Test fun bitrateBounds() {
        assertFalse(ExportValidator.validate(ExportSettings(videoBitrateKbps = 10), AspectRatio.R16_9, caps).ok)
        assertTrue(ExportValidator.suggestedBitrateKbps(1080, 30, VideoCodec.H265) < ExportValidator.suggestedBitrateKbps(1080, 30, VideoCodec.H264))
    }
    @Test fun estimatedSize() = assertEquals(((8000 + 128) * 1000L / 8) * 10, ExportValidator.estimatedSizeBytes(10 * S, ExportSettings()))
    @Test fun outputValidationFlagsProblems() {
        assertTrue(ExportValidator.validateOutput(10 * S, 10_050_000, true, true, true, 1000).isEmpty())
        assertEquals(1, ExportValidator.validateOutput(10 * S, 10 * S, true, true, false, 1000).size)
        assertTrue(ExportValidator.validateOutput(10 * S, 3 * S, true, false, false, 1000).isNotEmpty())
        assertTrue(ExportValidator.validateOutput(10 * S, 10 * S, false, false, false, 0).size >= 2)
    }
}
