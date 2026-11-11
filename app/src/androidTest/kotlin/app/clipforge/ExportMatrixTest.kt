package app.clipforge

import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.clipforge.TestKit.A
import app.clipforge.TestKit.add
import app.clipforge.TestKit.base
import app.clipforge.TestKit.vc
import app.clipforge.core.model.*
import app.clipforge.export.ExportEngine
import app.clipforge.export.ExportOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** Records which export configurations REALLY work on the attached device (results are logged under tag MATRIX and documented in TESTING.md). */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ExportMatrixTest {
    private fun run(label: String, short: Int, fps: Int, codec: VideoCodec, aspect: AspectRatio = AspectRatio.R16_9, kbps: Int = 8000, secs: Double = 2.0) {
        var p = base(A, aspect = aspect); p = add(p, "v1", vc("c1", A, 0.0, 0.0, secs))
        val t0 = System.currentTimeMillis()
        val r = runBlocking { ExportEngine(TestKit.ctx).export(p, ExportSettings(short, fps, codec, kbps)) { } }
        val ms = System.currentTimeMillis() - t0
        when (r) {
            is ExportOutcome.Success -> Log.i("MATRIX", "OK   $label -> ${r.width}x${r.height} ${r.durationUs / 1000}ms ${r.sizeBytes / 1024}KB enc=${r.encoderUsed} took=${ms}ms (${"%.1f".format(secs * 1000 / ms)}x realtime)")
            is ExportOutcome.Failure -> Log.i("MATRIX", "FAIL $label :: ${r.message.take(200)}")
            else -> Log.i("MATRIX", "?? $label")
        }
    }
    @Test fun m720p30() = run("720p30 H264", 720, 30, VideoCodec.H264, kbps = 5000)
    @Test fun m1080p30() = run("1080p30 H264", 1080, 30, VideoCodec.H264, kbps = 10000)
    @Test fun m1440p30() = run("1440p30 H264", 1440, 30, VideoCodec.H264, kbps = 18000)
    @Test fun m4k30() = run("2160p30 H264", 2160, 30, VideoCodec.H264, kbps = 35000)
    @Test fun m720p60() = run("720p60 H264", 720, 60, VideoCodec.H264, kbps = 8000)
    @Test fun m1080p60() = run("1080p60 H264", 1080, 60, VideoCodec.H264, kbps = 15000)
    @Test fun m1080p24() = run("1080p24 H264", 1080, 24, VideoCodec.H264, kbps = 8000)
    @Test fun m1080p30h265() = run("1080p30 H265", 1080, 30, VideoCodec.H265, kbps = 6000)
    @Test fun m4k30h265() = run("2160p30 H265", 2160, 30, VideoCodec.H265, kbps = 20000)
    @Test fun m1080x1920() = run("9:16 1080p30 H264", 1080, 30, VideoCodec.H264, AspectRatio.R9_16, 10000)
    @Test fun m1080square() = run("1:1 1080p30 H264", 1080, 30, VideoCodec.H264, AspectRatio.R1_1, 8000)
}
