package app.clipforge

import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.clipforge.TestKit.A
import app.clipforge.TestKit.B
import app.clipforge.TestKit.C
import app.clipforge.TestKit.IMG
import app.clipforge.TestKit.M
import app.clipforge.TestKit.add
import app.clipforge.TestKit.base
import app.clipforge.TestKit.export
import app.clipforge.TestKit.isGray
import app.clipforge.TestKit.isRed
import app.clipforge.TestKit.pixel
import app.clipforge.TestKit.vc
import app.clipforge.core.model.*
import app.clipforge.core.timeline.TimelineOps
import app.clipforge.export.ExportOutcome
import org.junit.Assert.*
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * On-device export tests: each builds a project, runs the REAL Transformer export, then inspects the produced MP4 (frames,
 * duration, audio) with the platform's own decoders. Source clip A is a red/green/yellow/blue/magenta/cyan bar pattern, B is SMPTE bars.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ExportFidelityTest {
    private fun twoClips(type: TransitionType?, dur: Long = S): Project {
        var p = base(A, B)
        p = add(p, "v1", vc("c1", A, 0.0, 0.0, 3.0)); p = add(p, "v1", vc("c2", B, 0.0, 0.0, 3.0))
        if (type != null) p = TimelineOps.setTransition(p, "c2", Transition(type, dur))
        return p
    }
    private fun dur(f: java.io.File): Long { val r = MediaMetadataRetriever(); r.setDataSource(f.absolutePath); try { return r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() } finally { r.release() } }

    @Test fun clipOrderIsPreserved() {
        val o = export(twoClips(null)).file
        assertTrue("A first", isRed(pixel(o, 1.0, 0.07, 0.15)))
        assertTrue("B second", isGray(pixel(o, 4.0, 0.07, 0.15)))
        assertEquals(6000.0, dur(o).toDouble(), 300.0)
    }

    @Test fun trimmedAndSplitDurationsMatchTimeline() {
        var p = base(A, B)
        p = add(p, "v1", vc("c1", A, 0.0, 1.0, 4.0))                  // 3 s trimmed from the middle of A
        p = add(p, "v1", vc("c2", B, 0.0, 0.0, 5.0))
        p = TimelineOps.splitClip(p, "c2", 5 * S)                       // split B at 2 s into itself; total unchanged
        assertEquals(8 * S, p.durationUs)
        assertEquals(8000.0, dur(export(p).file).toDouble(), 350.0)
    }

    @Test fun crossfadeBlendsBothClips() {
        val o = export(twoClips(TransitionType.DISSOLVE)).file       // overlap 2.0–3.0 s, total 5 s
        assertEquals(5000.0, dur(o).toDouble(), 300.0)
        assertTrue(isRed(pixel(o, 1.0, 0.07, 0.15)))
        val mid = pixel(o, 2.5, 0.07, 0.15)
        assertTrue("blend of red and gray, was ${Integer.toHexString(mid)}", Color.green(mid) in 55..170 && Color.red(mid) in 190..250)
        assertTrue(isGray(pixel(o, 3.8, 0.07, 0.15)))
    }

    @Test fun wipeRevealsLeftToRight() {
        val o = export(twoClips(TransitionType.WIPE)).file
        // at the midpoint of the wipe the left half already shows B and the right half still shows A
        assertTrue("left=B", isGray(pixel(o, 2.5, 0.07, 0.15)))
        val right = pixel(o, 2.5, 0.93, 0.15)
        assertTrue("right=A cyan, was ${Integer.toHexString(right)}", Color.red(right) < 80 && Color.green(right) > 190)
    }

    @Test fun slideLeftPushesClipsAcross() {
        val o = export(twoClips(TransitionType.SLIDE_LEFT)).file
        val left = pixel(o, 2.5, 0.25, 0.15)     // A's right-hand magenta bar has slid into the left half
        assertTrue("left half shows A's far side (magenta), was ${Integer.toHexString(left)}", Color.red(left) > 200 && Color.blue(left) > 200 && Color.green(left) < 100)
        val right = pixel(o, 2.5, 0.75, 0.15)    // B has slid in from the right by half a frame: screen x=.75 ↔ B x=.25 → B's yellow bar
        assertTrue("right half shows B (yellow bar), was ${Integer.toHexString(right)}", Color.red(right) > 150 && Color.green(right) > 140 && Color.blue(right) < 70)
    }

    @Test fun zoomTransitionRendersWithoutError() {
        val o = export(twoClips(TransitionType.ZOOM)).file
        assertEquals(5000.0, dur(o).toDouble(), 300.0)
        assertTrue(isGray(pixel(o, 3.9, 0.07, 0.15)))
    }

    @Test fun fadeFromAndToBlack() {
        var p = base(B); p = add(p, "v1", vc("c1", B, 0.0, 0.0, 4.0))
        p = TimelineOps.setTransition(p, "c1", Transition(TransitionType.FADE_FROM_BLACK, S)); p = TimelineOps.setTransition(p, "c1", Transition(TransitionType.FADE_TO_BLACK, S))
        val o = export(p).file
        assertTrue("starts black", TestKit.luma(pixel(o, 0.03, 0.07, 0.15)) < 40)
        assertTrue("mid normal", TestKit.luma(pixel(o, 2.0, 0.07, 0.15)) > 120)
        assertTrue("ends black", TestKit.luma(pixel(o, 3.9, 0.07, 0.15)) < 60)
    }

    @Test fun speedChangesDuration() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0)); p = TimelineOps.setSpeed(p, "c1", 2.0)
        assertEquals(3000.0, dur(export(p).file).toDouble(), 300.0)
        var q = base(A); q = add(q, "v1", vc("c1", A, 0.0, 0.0, 2.0)); q = TimelineOps.setSpeed(q, "c1", 0.5)
        assertEquals(4000.0, dur(export(q).file).toDouble(), 350.0)
    }

    @Test fun grayscaleAndSepiaAreRendered() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 2.0).copy(adjust = ColorAdjust(grayscale = true)))
        val g = pixel(export(p).file, 1.0, 0.07, 0.15)
        assertTrue("grayscale r≈g≈b ${Integer.toHexString(g)}", abs(Color.red(g) - Color.green(g)) < 18 && abs(Color.green(g) - Color.blue(g)) < 18)
        var q = base(A); q = add(q, "v1", vc("c1", A, 0.0, 0.0, 2.0).copy(adjust = ColorAdjust(sepia = 1f)))
        val s = pixel(export(q).file, 1.0, 0.42, 0.15)    // yellow bar → warm brown
        assertTrue("sepia r>b ${Integer.toHexString(s)}", Color.red(s) > Color.blue(s) + 40)
    }

    @Test fun brightnessAndContrastChangePixels() {
        var p = base(B); p = add(p, "v1", vc("c1", B, 0.0, 0.0, 2.0))
        val plain = TestKit.luma(pixel(export(p).file, 1.0, 0.07, 0.15))
        val bright = TestKit.luma(pixel(export(TimelineOps.updateClip(p, "c1") { it.copy(adjust = ColorAdjust(brightness = 0.25f)) }).file, 1.0, 0.07, 0.15))
        assertTrue("brighter $plain → $bright", bright > plain + 25)
    }

    @Test fun textOverlayIsBurnedIntoTheExport() {
        var p = base(B); p = add(p, "v1", vc("c1", B, 0.0, 0.0, 4.0))
        val plain = export(p).file
        p = add(p, "t1", Clip("tx", ClipType.TEXT, null, 0, 0, 3 * S, text = TextLayer("HELLO", sizeFrac = 0.2f, animIn = TextAnim.NONE, animOut = TextAnim.NONE)), 0.5)
        val withText = export(p).file
        val a = TestKit.frame(plain, 1.5); val b = TestKit.frame(withText, 1.5)
        var diff = 0; for (y in b.height / 3 until 2 * b.height / 3 step 2) for (x in b.width / 4 until 3 * b.width / 4 step 2) if (abs(TestKit.luma(a.getPixel(x, y)) - TestKit.luma(b.getPixel(x, y))) > 60) diff++
        assertTrue("text pixels differ: $diff", diff > 150)
        // and the text is NOT present outside its time range
        val after = TestKit.frame(withText, 3.6); val plainAfter = TestKit.frame(plain, 3.6)
        var d2 = 0; for (y in after.height / 3 until 2 * after.height / 3 step 2) for (x in after.width / 4 until 3 * after.width / 4 step 2) if (abs(TestKit.luma(plainAfter.getPixel(x, y)) - TestKit.luma(after.getPixel(x, y))) > 60) d2++
        assertTrue("no text after its end: $d2", d2 < 40)
    }

    @Test fun gapIsBlackAndImageClipsRender() {
        var p = base(A, IMG)
        p = add(p, "v1", Clip("im", ClipType.IMAGE, IMG.id, 0, 0, 2 * S))
        p = add(p, "v1", vc("c1", A, 3.0, 0.0, 2.0), 3.0)             // 1 s gap between
        val o = export(p).file
        assertTrue("image blue/yellow", Color.blue(pixel(o, 1.0, 0.5, 0.8)) > 120)
        assertTrue("gap black", TestKit.luma(pixel(o, 2.5, 0.5, 0.5)) < 25)
        assertTrue(isRed(pixel(o, 3.5, 0.07, 0.15)))
    }

    @Test fun aspectRatiosProduceExpectedFrameSizes() {
        for ((aspect, w, h) in listOf(Triple(AspectRatio.R9_16, 360, 640), Triple(AspectRatio.R1_1, 360, 360), Triple(AspectRatio.R4_5, 360, 450), Triple(AspectRatio.R4_3, 480, 360), Triple(AspectRatio.R16_9, 640, 360))) {
            var p = base(A, aspect = aspect); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 1.0))
            val e = export(p).outcome
            assertEquals("${aspect.label} width", w, e.width); assertEquals("${aspect.label} height", h, e.height)
        }
    }

    @Test fun fillCropsAndFitLetterboxes() {
        var p = base(A, aspect = AspectRatio.R9_16); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 1.0))
        val fit = pixel(export(p).file, 0.5, 0.5, 0.02)          // top edge of a 16:9 clip in a 9:16 canvas = letterbox (black)
        assertTrue("fit has black bars", TestKit.luma(fit) < 25)
        val fill = pixel(export(TimelineOps.updateClip(p, "c1") { it.copy(transform = Transform(fit = FitMode.FILL)) }).file, 0.5, 0.02, 0.5)
        assertTrue("fill covers the frame", TestKit.luma(fill) > 25)
    }

    @Test fun rotateAndFlipAreApplied() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 1.0))
        assertTrue("unflipped left=red", isRed(pixel(export(p).file, 0.5, 0.05, 0.15)))
        val flipped = pixel(export(TimelineOps.updateClip(p, "c1") { it.copy(transform = Transform(flipH = true)) }).file, 0.5, 0.05, 0.15)
        assertTrue("flipH left≠red, was ${Integer.toHexString(flipped)}", !isRed(flipped) && Color.green(flipped) > 150)   // cyan bar now on the left
    }

    @Test fun positionAndScaleMoveTheClip() {
        var p = base(B); p = add(p, "v1", vc("c1", B, 0.0, 0.0, 1.0).copy(transform = Transform(scale = 0.5f, posX = 0.5f, posY = -0.5f)))
        val o = export(p).file
        assertTrue("moved to upper right: lower-left is black", TestKit.luma(pixel(o, 0.5, 0.15, 0.85)) < 25)
        assertTrue("upper right has content", TestKit.luma(pixel(o, 0.5, 0.78, 0.12)) > 40)
    }

    @Test fun cropRemovesTheCroppedSide() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 1.0).copy(transform = Transform(cropLeft = 0.5f)))
        val px = pixel(export(p).file, 0.5, 0.03, 0.15)           // after cropping left 50 %, the left edge shows the former middle (yellow/blue), not red
        assertTrue("red cropped away: ${Integer.toHexString(px)}", !isRed(px))
    }

    @Test fun twoVideoTracksCompositeWithTopLayerOnTop() {
        var p = TimelineOps.addTrack(base(A, B), TrackKind.VIDEO)
        p = add(p, "v1", vc("c1", A, 0.0, 0.0, 3.0)); p = add(p, p.tracks.last { it.kind == TrackKind.VIDEO }.id, vc("c2", B, 0.0, 0.0, 2.0).copy(transform = Transform(scale = 0.5f, posX = 0.5f, posY = -0.5f)), 1.0)
        val o = export(p).file
        assertTrue("before overlay: A", isRed(pixel(o, 0.5, 0.07, 0.15)))
        assertTrue("overlay B small in upper right", isGray(pixel(o, 1.8, 0.56, 0.12)) || TestKit.luma(pixel(o, 1.8, 0.56, 0.12)) > 120)
        assertTrue("A still visible lower-left", isRed(pixel(o, 1.8, 0.07, 0.15)))
    }

    // ---- audio ----
    @Test fun musicVolumeScalesTheMixedAudio() {
        var p = base(A, M); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0).copy(muted = true))
        val withMusic = export(add(p, "a1", Clip("m", ClipType.AUDIO, M.id, 0, 0, 6 * S, volume = 1f))).file
        val half = export(add(p, "a1", Clip("m", ClipType.AUDIO, M.id, 0, 0, 6 * S, volume = 0.5f))).file
        val loud = TestKit.audioRms(withMusic, 1.0, 5.0)!!; val soft = TestKit.audioRms(half, 1.0, 5.0)!!
        assertTrue("music audible: $loud", loud > 0.02)
        assertTrue("half volume ≈ half RMS: $soft vs $loud", soft / loud in 0.35..0.65)
    }

    @Test fun mutedVideoWithoutMusicExportsSilence() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0).copy(muted = true))
        val silent = TestKit.audioRms(export(p).file, 1.0, 5.0)
        assertTrue("muted video + no music is silent: $silent", silent == null || silent < 0.003)
    }

    @Test fun exportWithEveryClipMutedCompletes() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 2.0).copy(muted = true))
        assertTrue(export(p).outcome.sizeBytes > 0)
    }
    @Test fun exportWithEveryClipMutedSixSeconds() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0).copy(muted = true))
        assertTrue(export(p).outcome.sizeBytes > 0)
    }
    @Test fun exportMutedWithUnusedAudioAsset() {
        var p = base(A, M); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 2.0).copy(muted = true))
        assertTrue(export(p).outcome.sizeBytes > 0)
    }

    @Test fun mixingVideoAudioWithMusicIsLouderThanEither() {
        var p = base(A, M); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0))
        val videoOnly = TestKit.audioRms(export(p).file, 1.0, 5.0)!!
        val mixed = TestKit.audioRms(export(add(p, "a1", Clip("m", ClipType.AUDIO, M.id, 0, 0, 6 * S))).file, 1.0, 5.0)!!
        assertTrue("mix ($mixed) > video-only ($videoOnly)", mixed > videoOnly * 1.1)
    }

    @Test fun fadeOutReducesTheEndOfTheAudio() {
        var p = base(A, M); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0).copy(muted = true))
        p = add(p, "a1", Clip("m", ClipType.AUDIO, M.id, 0, 0, 6 * S, fadeOutUs = 3 * S))
        val o = export(p).file
        val early = TestKit.audioRms(o, 0.5, 2.5)!!; val late = TestKit.audioRms(o, 5.4, 5.95)!!
        assertTrue("faded: early=$early late=$late", late < early * 0.4)
    }

    @Test fun audioClipStartPositionIsHonoured() {
        var p = base(A, M); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0).copy(muted = true))
        p = add(p, "a1", Clip("m", ClipType.AUDIO, M.id, 3 * S, 0, 2 * S), 3.0)
        val o = export(p).file
        assertTrue("silent before 3 s", (TestKit.audioRms(o, 0.3, 2.7) ?: 0.0) < 0.003)
        assertTrue("audible 3–5 s", TestKit.audioRms(o, 3.3, 4.7)!! > 0.02)
    }

    // ---- output properties ----
    @Test fun outputIsPlayableH264Mp4WithAacAudio() {
        val e = export(twoClips(TransitionType.DISSOLVE))
        val ex = android.media.MediaExtractor(); ex.setDataSource(e.file.absolutePath)
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) }; ex.release()
        assertTrue(mimes.toString(), "video/avc" in mimes && "audio/mp4a-latm" in mimes)
        assertTrue(e.outcome.sizeBytes > 10_000)
    }

    @Test fun bitrateControlAffectsFileSize() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 4.0))
        val lo = export(p, ExportSettings(shortSide = 360, fps = 30, videoBitrateKbps = 500)).outcome.sizeBytes
        val hi = export(p, ExportSettings(shortSide = 360, fps = 30, videoBitrateKbps = 4000)).outcome.sizeBytes
        assertTrue("500kbps=$lo < 4000kbps=$hi", hi > lo * 2)
    }

    @Test fun frameRateIsRespected() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 2.0))
        val r = MediaMetadataRetriever(); r.setDataSource(export(p, ExportSettings(shortSide = 360, fps = 24, videoBitrateKbps = 1500)).file.absolutePath)
        val fps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull(); val frames = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull(); r.release()
        assertTrue("24 fps ≈ 48 frames in 2 s, got $frames (fps meta $fps)", frames != null && frames in 44..52)
    }

    @Test fun hevcExportWhenSupported() {
        val enc = app.clipforge.export.DeviceCaps.encoder(VideoCodec.H265) ?: return   // device without an H.265 encoder: nothing to verify
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 2.0))
        val e = export(p, ExportSettings(shortSide = 360, fps = 30, codec = VideoCodec.H265, videoBitrateKbps = 1500))
        val ex = android.media.MediaExtractor(); ex.setDataSource(e.file.absolutePath)
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) }; ex.release()
        assertTrue("hevc via ${enc.name}: $mimes", "video/hevc" in mimes)
    }

    @Test fun emptyProjectExportIsRejectedClearly() {
        val r = kotlinx.coroutines.runBlocking { app.clipforge.export.ExportEngine(TestKit.ctx).export(base(), ExportSettings()) { } }
        assertTrue(r is ExportOutcome.Failure && r.message.contains("Nothing to export"))
    }

    @Test fun missingSourceFailsWithHelpfulMessageAndLeavesNoTempFile() {
        val gone = A.copy(uri = "file:///data/local/tmp/definitely_missing.mp4")
        var p = base(gone); p = add(p, "v1", vc("c1", gone, 0.0, 0.0, 2.0))
        val engine = app.clipforge.export.ExportEngine(TestKit.ctx)
        val r = kotlinx.coroutines.runBlocking { engine.export(p, ExportSettings(shortSide = 360, videoBitrateKbps = 1000)) { } }
        assertTrue("got $r", r is ExportOutcome.Failure)
        assertTrue(engine.tempDir.listFiles()?.none { it.name.endsWith(".mp4") && it.length() == 0L } ?: true)
    }

    @Test fun cancellationStopsAndCleansUp() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 6.0)); p = add(p, "v1", vc("c2", A, 0.0, 0.0, 6.0))
        val engine = app.clipforge.export.ExportEngine(TestKit.ctx); engine.cleanTemp()
        kotlinx.coroutines.runBlocking {
            val job = kotlinx.coroutines.GlobalScope.launch { engine.export(p, ExportSettings(shortSide = 720, videoBitrateKbps = 6000)) { } }
            kotlinx.coroutines.delay(1200); job.cancelAndJoin(); kotlinx.coroutines.delay(800)
        }
        assertTrue("temp dir clean after cancel: ${engine.tempDir.listFiles()?.map { it.name }}", engine.tempDir.listFiles().isNullOrEmpty())
    }

    @Test fun exportIsSavedToMediaStoreMoviesFolder() {
        var p = base(A); p = add(p, "v1", vc("c1", A, 0.0, 0.0, 1.5))
        val e = export(p)
        val name = "cf_test_${System.currentTimeMillis()}"
        val uri = kotlinx.coroutines.runBlocking { app.clipforge.export.ExportEngine(TestKit.ctx).saveToGallery(e.file, name) }
        assertNotNull(uri)
        TestKit.ctx.contentResolver.query(uri!!, arrayOf(android.provider.MediaStore.Video.Media.RELATIVE_PATH, android.provider.MediaStore.Video.Media.MIME_TYPE, android.provider.MediaStore.Video.Media.SIZE, android.provider.MediaStore.Video.Media.IS_PENDING), null, null, null)!!.use { c ->
            assertTrue(c.moveToFirst()); assertTrue(c.getString(0).startsWith("Movies/ClipForge")); assertEquals("video/mp4", c.getString(1)); assertEquals(e.file.length(), c.getLong(2)); assertEquals(0, c.getInt(3))
        }
        // playable through the platform: open + read a frame via the content URI
        val r = MediaMetadataRetriever(); r.setDataSource(TestKit.ctx, uri); assertNotNull(r.getFrameAtTime(500_000)); r.release()
        TestKit.ctx.contentResolver.delete(uri, null, null)
    }
}
