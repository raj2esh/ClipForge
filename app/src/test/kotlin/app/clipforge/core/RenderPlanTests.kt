package app.clipforge.core

import app.clipforge.core.model.*
import app.clipforge.core.timeline.*
import app.clipforge.render.*
import kotlin.test.*

private const val S = US_PER_SEC
class RenderPlanTests {
    private fun base(vararg clips: Clip, audio: List<Clip> = emptyList(), text: List<Clip> = emptyList()) = Project(
        id = "p", name = "n", createdAt = 0, modifiedAt = 0,
        assets = listOf(MediaAsset("a", MediaKind.VIDEO, "u", "a", 60 * S, 1280, 720, hasAudio = true), MediaAsset("m", MediaKind.AUDIO, "u2", "m", 30 * S)),
        tracks = listOf(Track("v", TrackKind.VIDEO, "V", clips = clips.toList()), Track("a", TrackKind.AUDIO, "A", clips = audio), Track("t", TrackKind.TEXT, "T", clips = text)))
    private fun v(id: String, start: Long, dur: Long) = Clip(id, ClipType.VIDEO, "a", start, 0, dur)
    private val canvas = OutputSize(1280, 720)

    @Test fun singleTrackWithoutTransitionsUsesOneLane() {
        val plan = RenderPlanner.plan(base(v("1", 0, 5 * S), v("2", 5 * S, 3 * S)), canvas)
        assertEquals(1, plan.videoLanes.size); assertEquals(0, plan.transitions.size)
        assertEquals(2, plan.videoLanes[0].entries.size); assertEquals(8 * S, plan.durationUs)
    }
    @Test fun gapsBecomeGapEntries() {
        val plan = RenderPlanner.plan(base(v("1", 2 * S, 3 * S), v("2", 8 * S, 1 * S)), canvas)
        val e = plan.videoLanes[0].entries
        assertEquals(listOf(2 * S, 3 * S, 3 * S, 1 * S), e.map { (it as? LaneEntry.Gap)?.durationUs ?: (it as LaneEntry.Item).clip.durationUs })
    }
    @Test fun overlapTransitionUsesTwoLanesAlternating() {
        var p = base(v("1", 0, 5 * S), v("2", 5 * S, 5 * S), v("3", 10 * S, 5 * S))
        p = TimelineOps.setTransition(p, "2", Transition(TransitionType.DISSOLVE, S))
        p = TimelineOps.setTransition(p, "3", Transition(TransitionType.SLIDE_LEFT, S))
        val plan = RenderPlanner.plan(p, canvas)
        assertEquals(2, plan.videoLanes.size)
        assertEquals(2, plan.transitions.size)
        val lane0 = plan.videoLanes[0].entries.filterIsInstance<LaneEntry.Item>().map { it.clip.id }
        val lane1 = plan.videoLanes[1].entries.filterIsInstance<LaneEntry.Item>().map { it.clip.id }
        assertEquals(listOf("1", "3"), lane0); assertEquals(listOf("2"), lane1)
        // total timeline length: 15 − 2 transitions of 1 s
        assertEquals(13 * S, plan.durationUs)
        // every lane's entries must sum to non-overlapping contiguous time
        for (l in plan.videoLanes) { var t = 0L; for (e in l.entries) t += when (e) { is LaneEntry.Gap -> e.durationUs; is LaneEntry.Item -> e.clip.durationUs } }
        val sp = plan.transitions[0]; assertEquals(4 * S, sp.startUs); assertEquals(5 * S, sp.endUs)
    }
    @Test fun audioCrossfadesAcrossTheOverlap() {
        var p = base(v("1", 0, 5 * S), v("2", 5 * S, 5 * S)); p = TimelineOps.setTransition(p, "2", Transition(TransitionType.DISSOLVE, S))
        val items = RenderPlanner.plan(p, canvas).videoLanes.flatMap { it.entries }.filterIsInstance<LaneEntry.Item>()
        assertEquals(S, items.first { it.clip.id == "1" }.audioFadeOutUs); assertEquals(S, items.first { it.clip.id == "2" }.audioFadeInUs)
    }
    @Test fun hiddenTracksAreNotRendered() {
        val p = TimelineOps.setTrackVisible(base(v("1", 0, 5 * S)), "v", false)
        assertTrue(RenderPlanner.plan(p, canvas).videoLanes.isEmpty())
    }
    @Test fun missingMediaIsSkippedWithWarning() {
        val p = base(Clip("x", ClipType.VIDEO, "gone", 0, 0, 3 * S), v("1", 3 * S, 2 * S))
        val plan = RenderPlanner.plan(p, canvas)
        assertEquals(1, plan.videoLanes[0].entries.filterIsInstance<LaneEntry.Item>().size); assertTrue(plan.warnings.any { "missing" in it })
    }
    @Test fun textAndAudioCollected() {
        val p = base(v("1", 0, 5 * S), audio = listOf(Clip("m1", ClipType.AUDIO, "m", S, 0, 4 * S)), text = listOf(Clip("t1", ClipType.TEXT, null, 0, 0, 2 * S, text = TextLayer("hi"))))
        val plan = RenderPlanner.plan(p, canvas)
        assertEquals(1, plan.overlays.size); assertEquals(1, plan.audioLanes.size)
        assertEquals(S, (plan.audioLanes[0].entries[0] as LaneEntry.Gap).durationUs)
    }
    @Test fun laneLimitWarns() {
        var p = base(v("1", 0, 5 * S))
        repeat(5) { p = TimelineOps.addTrack(p, TrackKind.VIDEO); p = TimelineOps.addClip(p, p.tracks.last().id, v("x$it", 0, S)) }
        val plan = RenderPlanner.plan(p, canvas)
        assertEquals(RenderPlanner.MAX_VIDEO_LANES, plan.videoLanes.size); assertTrue(plan.warnings.any { "simultaneous" in it })
    }
}

class TransitionMathTests {
    private val span = { type: TransitionType, out: Int, inn: Int -> listOf(TransitionSpan(out, inn, type, 4 * S, 5 * S)) }
    @Test fun noTransitionIsIdentity() = assertEquals(LaneFrame(), TransitionMath.laneFrame(emptyList(), 0, 0))
    @Test fun outsideSpanIsIdentity() = assertEquals(LaneFrame(), TransitionMath.laneFrame(span(TransitionType.DISSOLVE, 0, 1), 1, 3 * S))
    @Test fun dissolveIncomingOnTopFadesIn() {
        val s = span(TransitionType.DISSOLVE, 0, 1)
        assertEquals(0f, TransitionMath.laneFrame(s, 1, 4 * S).alpha); assertEquals(0.5f, TransitionMath.laneFrame(s, 1, 4_500_000).alpha, 1e-4f)
        assertEquals(1f, TransitionMath.laneFrame(s, 0, 4_500_000).alpha)
    }
    @Test fun dissolveOutgoingOnTopFadesOut() {
        val s = span(TransitionType.DISSOLVE, 1, 0)           // outgoing is lane 1 (top)
        assertEquals(0.5f, TransitionMath.laneFrame(s, 1, 4_500_000).alpha, 1e-4f); assertEquals(1f, TransitionMath.laneFrame(s, 0, 4_500_000).alpha)
        assertEquals(1f, TransitionMath.laneFrame(s, 1, 4 * S).alpha); assertEquals(0f, TransitionMath.laneFrame(s, 1, 5 * S).alpha, 1e-4f)
    }
    @Test fun slideLeftPushesOutgoingAndPullsIncoming() {
        val s = span(TransitionType.SLIDE_LEFT, 0, 1)
        assertEquals(2f, TransitionMath.laneFrame(s, 1, 4 * S).offsetX, 1e-5f); assertEquals(0f, TransitionMath.laneFrame(s, 1, 5 * S).offsetX, 1e-5f)
        assertEquals(0f, TransitionMath.laneFrame(s, 0, 4 * S).offsetX, 1e-5f); assertEquals(-2f, TransitionMath.laneFrame(s, 0, 5 * S).offsetX, 1e-5f)
        assertEquals(-TransitionMath.laneFrame(s, 1, 4_300_000).offsetX, TransitionMath.laneFrame(span(TransitionType.SLIDE_RIGHT, 0, 1), 1, 4_300_000).offsetX, 1e-5f)
    }
    @Test fun zoomScalesBothLanes() {
        val s = span(TransitionType.ZOOM, 0, 1)
        assertEquals(0.4f, TransitionMath.laneFrame(s, 1, 4 * S).scaleX, 1e-4f); assertEquals(1f, TransitionMath.laneFrame(s, 1, 5 * S).scaleX, 1e-4f)
        assertEquals(1.6f, TransitionMath.laneFrame(s, 0, 5 * S).scaleX, 1e-4f)
    }
    @Test fun wipeIsLeftToTheShader() = assertEquals(LaneFrame(), TransitionMath.laneFrame(span(TransitionType.WIPE, 0, 1), 1, 4_500_000))
}
