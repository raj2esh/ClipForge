package app.clipforge

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.clipforge.core.model.*
import app.clipforge.core.storage.ProjectStore
import app.clipforge.media.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@UnstableApi
@RunWith(AndroidJUnit4::class)
class MediaIntegrationTest {
    private val ctx get() = TestKit.ctx

    @Test fun probeReadsVideoMetadata() {
        val r = MediaProbe(ctx).probe(Uri.fromFile(TestKit.assetFile("clip_a_720p.mp4")), "a.mp4") as ProbeResult.Ok
        val a = r.asset
        assertEquals(MediaKind.VIDEO, a.kind); assertEquals(1280, a.width); assertEquals(720, a.height); assertEquals(0, a.rotation)
        assertEquals(6_000_000.0, a.durationUs.toDouble(), 100_000.0); assertEquals(30f, a.frameRate, 1f)
        assertEquals("video/avc", a.videoCodec); assertEquals("audio/mp4a-latm", a.audioCodec); assertTrue(a.hasAudio)
    }
    @Test fun probeDetectsMissingAudioTrack() = assertFalse(((MediaProbe(ctx).probe(Uri.fromFile(TestKit.assetFile("clip_c_portrait_silent.mp4")), "c.mp4")) as ProbeResult.Ok).asset.hasAudio)
    @Test fun probeReadsImageAndAudio() {
        val ir = MediaProbe(ctx).probe(Uri.fromFile(TestKit.assetFile("image_png.png")), "i.png"); assertTrue("image probe: $ir", ir is ProbeResult.Ok); val img = (ir as ProbeResult.Ok).asset
        assertEquals(MediaKind.IMAGE, img.kind); assertEquals(800, img.width); assertEquals(600, img.height)
        val au = (MediaProbe(ctx).probe(Uri.fromFile(TestKit.assetFile("music_15s.m4a")), "m.m4a") as ProbeResult.Ok).asset
        assertEquals(MediaKind.AUDIO, au.kind); assertEquals(15_000_000.0, au.durationUs.toDouble(), 200_000.0); assertEquals("audio/mp4a-latm", au.audioCodec)
    }
    @Test fun corruptAndUnsupportedFilesFailGracefully() {
        val junk = File(ctx.cacheDir, "junk.mp4").apply { writeBytes(ByteArray(2000) { (it * 31).toByte() }) }
        assertTrue(MediaProbe(ctx).probe(Uri.fromFile(junk), "junk.mp4") is ProbeResult.Failed)
        val txt = File(ctx.cacheDir, "notes.txt").apply { writeText("hello") }
        assertTrue(MediaProbe(ctx).probe(Uri.fromFile(txt), "notes.txt") is ProbeResult.Failed)
        val trunc = File(ctx.cacheDir, "trunc.mp4").apply { writeBytes(TestKit.assetFile("clip_a_720p.mp4").readBytes().copyOf(3000)) }
        val r = MediaProbe(ctx).probe(Uri.fromFile(trunc), "trunc.mp4"); assertTrue("truncated file must not crash: $r", r is ProbeResult.Failed || r is ProbeResult.Ok)
        assertTrue(MediaProbe(ctx).probe(Uri.fromFile(File("/nonexistent/x.mp4")), "x.mp4") is ProbeResult.Failed)
    }

    @Test fun thumbnailsAreGeneratedCachedAndBounded() = runBlocking {
        val cache = ThumbnailCache(ctx); val a = TestKit.A
        val t1 = cache.get(a, 1_000_000, 96); assertNotNull(t1); assertTrue("scaled, not full-res: ${t1!!.height}", t1.height <= 100 && t1.width <= 200)
        val before = cache.decodeCount
        val t2 = cache.get(a, 1_100_000, 96)            // same 500 ms bucket → cache hit
        assertSame(t1, t2); assertEquals(before, cache.decodeCount)
        repeat(12) { cache.get(a, it * 500_000L, 96) }
        assertTrue("cache stays within its cap: ${cache.cacheBytes}", cache.cacheBytes <= 48 * 1024 * 1024)
        val img = cache.get(TestKit.IMG, 0, 96); assertNotNull(img)
        cache.trimMemory(); assertEquals(0, cache.cacheBytes); cache.release()
    }

    @Test fun thumbnailDecodeIsCancellable() = runBlocking {
        val cache = ThumbnailCache(ctx); val a = TestKit.A
        val job = launch { for (i in 0 until 60) cache.get(a, i * 100_000L, 96) }
        kotlinx.coroutines.delay(30); job.cancel(); job.join()
        assertTrue("cancelled early: decoded ${cache.decodeCount}", cache.decodeCount < 60); cache.release()
    }

    @Test fun waveformIsExtractedAndCached() = runBlocking {
        val ex = WaveformExtractor(ctx); val m = TestKit.M
        File(ctx.cacheDir, "waveforms/${m.id}.pk").delete()
        val w = ex.load(m)!!
        assertEquals(15_000.0 / Waveform.PEAK_MS, w.peaks.size.toDouble(), 40.0)
        assertTrue("tone has energy: ${w.peakAt(5_000_000)}", w.peakAt(5_000_000) > 0.1f)
        assertTrue(File(ctx.cacheDir, "waveforms/${m.id}.pk").exists())
        assertEquals(w.peaks.size, WaveformExtractor(ctx).load(m)!!.peaks.size)       // from disk
    }

    @Test fun voiceRecorderStreamsAWavFile() {
        val rec = app.clipforge.audio.VoiceRecorder(); val f = File(ctx.cacheDir, "rec.wav")
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(ctx.packageName, android.Manifest.permission.RECORD_AUDIO)
        }
        assertTrue(rec.start(f)); Thread.sleep(1200); val out = rec.stop()
        assertNotNull(out); assertTrue(out!!.length() > 44 + 44100)
        val r = MediaProbe(ctx).probe(Uri.fromFile(out), "rec.wav") as ProbeResult.Ok
        assertEquals(MediaKind.AUDIO, r.asset.kind); assertEquals(1_200_000.0, r.asset.durationUs.toDouble(), 400_000.0)
    }

    @Test fun audioExtractionCopiesTheVideoSoundtrack() {
        val out = File(ctx.cacheDir, "extracted.m4a"); out.delete()
        assertNull(app.clipforge.audio.AudioExtractor.extract(ctx, Uri.fromFile(TestKit.assetFile("clip_a_720p.mp4")), out))
        val a = (MediaProbe(ctx).probe(Uri.fromFile(out), "x.m4a") as ProbeResult.Ok).asset
        assertEquals(MediaKind.AUDIO, a.kind); assertEquals(6_000_000.0, a.durationUs.toDouble(), 300_000.0)
        assertNotNull(app.clipforge.audio.AudioExtractor.extract(ctx, Uri.fromFile(TestKit.assetFile("clip_c_portrait_silent.mp4")), File(ctx.cacheDir, "none.m4a")))   // no audio → clear error
    }

    @Test fun importManagerImportsAndReportsFailures() = runBlocking {
        val store = ProjectStore(File(ctx.cacheDir, "itest-projects").also { it.deleteRecursively() })
        val p = store.create("imp"); val im = ImportManager(ctx, store)
        val junk = File(ctx.cacheDir, "bad.mp4").apply { writeBytes(ByteArray(500)) }
        val res = im.import(p.id, listOf(Uri.fromFile(TestKit.assetFile("clip_b_720p.mp4")), Uri.fromFile(junk)))
        assertNotNull(res[0].asset); assertNull(res[0].error); assertNull(res[1].asset); assertNotNull(res[1].error)
        assertTrue(im.isAvailable(res[0].asset!!)); assertFalse(im.isAvailable(res[0].asset!!.copy(uri = "file:///nope/x.mp4")))
    }

    @Test fun relinkingReplacesTheMissingFile() = runBlocking {
        val store = ProjectStore(File(ctx.cacheDir, "itest-projects2").also { it.deleteRecursively() })
        val p = store.create("rl"); val im = ImportManager(ctx, store)
        val old = TestKit.B.copy(uri = "file:///gone/b.mp4")
        val (n, err) = im.relink(p.id, old, Uri.fromFile(TestKit.assetFile("clip_b_720p.mp4")))
        assertNull(err); assertEquals(old.id, n!!.id); assertTrue(im.isAvailable(n))
        val (bad, err2) = im.relink(p.id, old, Uri.fromFile(TestKit.assetFile("music_15s.m4a")))
        assertNull(bad); assertNotNull(err2)
    }

    @Test fun projectPersistsAndRestoresOnDevice() {
        val store = ProjectStore(File(ctx.filesDir, "itest-store").also { it.deleteRecursively() })
        var p = store.create("Device project", AspectRatio.R4_5)
        p = p.copy(assets = listOf(TestKit.A, TestKit.M))
        p = TestKit.add(p, p.tracks.first { it.kind == TrackKind.VIDEO }.id, TestKit.vc("c1", TestKit.A, 0.0, 1.0, 5.0).copy(speed = 2.0, adjust = ColorAdjust(vignette = .4f, preset = "Vintage")))
        p = TestKit.add(p, p.tracks.first { it.kind == TrackKind.AUDIO }.id, Clip("m", ClipType.AUDIO, TestKit.M.id, 0, 0, 3 * S, volume = .7f, fadeOutUs = S))
        store.save(p)
        val restored = (ProjectStore(File(ctx.filesDir, "itest-store")).load(p.id) as ProjectStore.LoadResult.Ok).project   // fresh store instance = "after restart"
        assertEquals(p, restored)
        assertEquals("Device project", store.list().single().name)
    }
}
