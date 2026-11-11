package app.clipforge.core

import app.clipforge.core.model.*
import app.clipforge.media.Waveform
import app.clipforge.render.FadeGain
import app.clipforge.render.OverlayAnim
import kotlin.test.*

private const val S = US_PER_SEC

class FadeGainTests {
    @Test fun unityWithoutFades() = assertEquals(1f, FadeGain.gainAt(5 * S, 10 * S, 1f, 0, 0))
    @Test fun volumeScales() = assertEquals(0.5f, FadeGain.gainAt(5 * S, 10 * S, 0.5f, 0, 0))
    @Test fun fadeInRamp() {
        assertEquals(0f, FadeGain.gainAt(0, 10 * S, 1f, 2 * S, 0)); assertEquals(0.5f, FadeGain.gainAt(S, 10 * S, 1f, 2 * S, 0), 1e-5f); assertEquals(1f, FadeGain.gainAt(3 * S, 10 * S, 1f, 2 * S, 0))
    }
    @Test fun fadeOutRamp() {
        assertEquals(1f, FadeGain.gainAt(7 * S, 10 * S, 1f, 0, 2 * S)); assertEquals(0.5f, FadeGain.gainAt(9 * S, 10 * S, 1f, 0, 2 * S), 1e-5f); assertEquals(0f, FadeGain.gainAt(10 * S, 10 * S, 1f, 0, 2 * S), 1e-5f)
    }
    @Test fun fadesMultiplyWithVolume() = assertEquals(0.25f, FadeGain.gainAt(S, 10 * S, 0.5f, 2 * S, 0), 1e-5f)
    @Test fun neverNegative() { for (t in -S..11 * S step 250_000) assertTrue(FadeGain.gainAt(t, 10 * S, 1f, 2 * S, 2 * S) >= 0f) }
}

class OverlayAnimTests {
    @Test fun invisibleOutsideClipRange() {
        assertEquals(0f, OverlayAnim.at(S - 1, S, 4 * S, TextAnim.FADE, TextAnim.FADE, 500_000).alpha)
        assertEquals(0f, OverlayAnim.at(4 * S, S, 4 * S, TextAnim.FADE, TextAnim.FADE, 500_000).alpha)
    }
    @Test fun fadeInAndOut() {
        assertEquals(0f, OverlayAnim.at(S, S, 4 * S, TextAnim.FADE, TextAnim.FADE, 500_000).alpha, 1e-5f)
        assertEquals(0.5f, OverlayAnim.at(S + 250_000, S, 4 * S, TextAnim.FADE, TextAnim.FADE, 500_000).alpha, 1e-5f)
        assertEquals(1f, OverlayAnim.at(2 * S, S, 4 * S, TextAnim.FADE, TextAnim.FADE, 500_000).alpha)
        assertEquals(0.5f, OverlayAnim.at(4 * S - 250_000, S, 4 * S, TextAnim.FADE, TextAnim.FADE, 500_000).alpha, 1e-5f)
    }
    @Test fun noneIsAlwaysOpaque() = assertEquals(1f, OverlayAnim.at(S, S, 4 * S, TextAnim.NONE, TextAnim.NONE, 500_000).alpha)
    @Test fun typewriterRevealsFraction() {
        assertEquals(0f, OverlayAnim.at(S, S, 4 * S, TextAnim.TYPEWRITER, TextAnim.NONE, S).visibleFraction, 1e-5f)
        assertEquals(0.5f, OverlayAnim.at(S + 500_000, S, 4 * S, TextAnim.TYPEWRITER, TextAnim.NONE, S).visibleFraction, 1e-5f)
        assertEquals(1f, OverlayAnim.at(3 * S, S, 4 * S, TextAnim.TYPEWRITER, TextAnim.NONE, S).visibleFraction)
    }
    @Test fun scaleGrowsToFull() {
        assertEquals(0.5f, OverlayAnim.at(S, S, 4 * S, TextAnim.SCALE, TextAnim.NONE, S).scale, 1e-5f); assertEquals(1f, OverlayAnim.at(3 * S, S, 4 * S, TextAnim.SCALE, TextAnim.NONE, S).scale)
    }
    @Test fun slideStartsOffsetAndSettles() {
        assertTrue(OverlayAnim.at(S + 1, S, 4 * S, TextAnim.SLIDE_UP, TextAnim.NONE, S).dy != 0f); assertEquals(0f, OverlayAnim.at(3 * S, S, 4 * S, TextAnim.SLIDE_UP, TextAnim.NONE, S).dy)
    }
    @Test fun animationNeverLongerThanHalfTheClip() {
        // a 1 s clip with a 5 s animation must still reach full opacity in the middle
        assertEquals(1f, OverlayAnim.at(500_000, 0, S, TextAnim.FADE, TextAnim.FADE, 5 * S).alpha, 1e-5f)
    }
}

class WaveformTests {
    private val w = Waveform(ByteArray(100) { (it * 2).toByte() })   // 20 ms per peak
    @Test fun peakIndexing() { assertEquals(0f, w.peakAt(0)); assertEquals(20 * 2 / 255f, w.peakAt(400_000), 1e-4f) }
    @Test fun maxOverRange() = assertEquals(28 / 255f, w.maxIn(200_000, 300_000), 0.05f)
    @Test fun outOfRangeIsZero() { assertEquals(0f, w.peakAt(10_000_000)); assertEquals(0f, w.maxIn(10_000_000, 11_000_000)) }
}
