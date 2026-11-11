package app.clipforge

import android.media.MediaMetadataRetriever
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.clipforge.TestKit.A
import app.clipforge.TestKit.M
import app.clipforge.TestKit.add
import app.clipforge.TestKit.base
import app.clipforge.TestKit.vc
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.model.*
import app.clipforge.export.ExportState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Exports through the real ExportManager → ExportService (separate `:export` process) → MediaStore path. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ExportServiceTest {
    private val mgr get() = (TestKit.ctx.applicationContext as ClipForgeApp).container.exportManager
    private fun project(secs: Double = 2.0): Project { var p = base(A, M); p = add(p, "v1", vc("c1", A, 0.0, 0.0, secs)); return add(p, "a1", Clip("m", ClipType.AUDIO, M.id, 0, 0, (secs * S).toLong())) }
    private fun await(timeoutMs: Long = 90_000): ExportState {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { val s = mgr.state.value; if (s is ExportState.Done || s is ExportState.Failed) return s; Thread.sleep(200) }
        fail("export did not finish: ${mgr.state.value}"); error("unreachable")
    }
    private fun runOnce(): ExportState.Done {
        mgr.dismiss()
        mgr.start(project(), ExportSettings(shortSide = 720, fps = 30, videoBitrateKbps = 4000))
        val s = await(); assertTrue("state=$s", s is ExportState.Done); s as ExportState.Done
        val r = MediaMetadataRetriever(); r.setDataSource(TestKit.ctx, s.savedUri)
        assertEquals(2000.0, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toDouble(), 350.0); assertEquals("yes", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)); r.release()
        TestKit.ctx.contentResolver.delete(s.savedUri!!, null, null)
        return s
    }

    @Test fun exportRunsInSeparateProcessAndCompletes() { val s = runOnce(); assertEquals(1280, s.outcome.width) }

    @Test fun tenBackToBackExportsAllComplete() { repeat(10) { i -> val t0 = System.currentTimeMillis(); runOnce(); android.util.Log.i("ES", "export $i ok in ${System.currentTimeMillis() - t0} ms") } }

    @Test fun cancelStopsTheJobAndLeavesNoTempFiles() {
        mgr.dismiss(); mgr.start(project(6.0), ExportSettings(shortSide = 1080, fps = 30, videoBitrateKbps = 8000))
        Thread.sleep(1500); mgr.cancel(); Thread.sleep(2500)
        assertTrue(mgr.state.value is ExportState.Idle)
        assertTrue("no leftovers: ${java.io.File(TestKit.ctx.cacheDir, "exports").listFiles()?.map { it.name }}", java.io.File(TestKit.ctx.cacheDir, "exports").listFiles().isNullOrEmpty())
        runOnce()                                   // and a new export works right after a cancel
    }
}
