package app.clipforge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import app.clipforge.core.model.*
import app.clipforge.core.timeline.TimelineOps
import app.clipforge.export.ExportEngine
import app.clipforge.export.ExportOutcome
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteOrder
import kotlin.math.sqrt

const val S = US_PER_SEC

/** Shared helpers for the on-device integration tests. */
@UnstableApi
object TestKit {
    val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val testCtx: Context get() = InstrumentationRegistry.getInstrumentation().context

    /** Copies a bundled test asset into app storage and returns its file. */
    fun assetFile(name: String): File {
        val f = File(File(ctx.filesDir, "testmedia").also { it.mkdirs() }, name)
        if (!f.exists()) testCtx.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }
    fun asset(name: String, kind: MediaKind, durS: Double, w: Int = 0, h: Int = 0, audio: Boolean = true) =
        MediaAsset("as_$name", kind, Uri.fromFile(assetFile(name)).toString(), name, (durS * S).toLong(), w, h, hasAudio = audio, isPrivateCopy = true)
    val A get() = asset("clip_a_720p.mp4", MediaKind.VIDEO, 6.0, 1280, 720)
    val B get() = asset("clip_b_720p.mp4", MediaKind.VIDEO, 5.0, 1280, 720)
    val C get() = asset("clip_c_portrait_silent.mp4", MediaKind.VIDEO, 2.0, 540, 960, audio = false)
    val IMG get() = asset("image_png.png", MediaKind.IMAGE, 0.0, 800, 600, audio = false)
    val M get() = asset("music_15s.m4a", MediaKind.AUDIO, 15.0)

    fun base(vararg a: MediaAsset, aspect: AspectRatio = AspectRatio.R16_9) = Project(id = "t", name = "t", createdAt = 0, modifiedAt = 0, aspect = aspect, assets = a.toList(),
        tracks = listOf(Track("v1", TrackKind.VIDEO, "V1"), Track("a1", TrackKind.AUDIO, "A"), Track("t1", TrackKind.TEXT, "T")))
    fun vc(id: String, a: MediaAsset, startS: Double, inS: Double, outS: Double) = Clip(id, ClipType.VIDEO, a.id, (startS * S).toLong(), (inS * S).toLong(), (outS * S).toLong())
    fun add(p: Project, track: String, c: Clip, at: Double? = null) = TimelineOps.addClip(p, track, c, at?.let { (it * S).toLong() })

    class Exported(val file: File, val outcome: ExportOutcome.Success)
    fun export(p: Project, s: ExportSettings = ExportSettings(shortSide = 360, fps = 30, videoBitrateKbps = 2000)): Exported {
        val e = ExportEngine(ctx)
        val r = runBlocking { e.export(p, s) { } }
        check(r is ExportOutcome.Success) { "export failed: $r" }
        return Exported(r.file, r)
    }

    /** Pixel (fractional coords) of the frame at [tS] seconds. */
    fun pixel(f: File, tS: Double, fx: Double, fy: Double): Int {
        val r = MediaMetadataRetriever(); r.setDataSource(f.absolutePath)
        try {
            val bmp = r.getFrameAtTime((tS * S).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: error("no frame at $tS")
            return bmp.getPixel((fx * (bmp.width - 1)).toInt(), (fy * (bmp.height - 1)).toInt())
        } finally { r.release() }
    }
    fun frame(f: File, tS: Double): Bitmap { val r = MediaMetadataRetriever(); r.setDataSource(f.absolutePath); try { return r.getFrameAtTime((tS * S).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)!! } finally { r.release() } }
    fun luma(c: Int) = (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c))

    /** RMS (0..1) of decoded audio in [fromS, toS]; null if the file has no audio track. */
    fun audioRms(f: File, fromS: Double, toS: Double): Double? {
        val ex = MediaExtractor(); ex.setDataSource(f.absolutePath)
        var track = -1
        for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")) { track = i; break }
        if (track < 0) { ex.release(); return null }
        ex.selectTrack(track); ex.seekTo((fromS * S).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val fmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); codec.configure(fmt, null, null, 0); codec.start()
        val info = MediaCodec.BufferInfo(); var inDone = false; var done = false; var sum = 0.0; var n = 0L
        val deadline = System.currentTimeMillis() + 15_000     // a decoder that never signals EOS must not hang the suite
        try {
            while (!done && System.currentTimeMillis() < deadline) {
                if (!inDone) { val i = codec.dequeueInputBuffer(5000); if (i >= 0) { val sz = ex.readSampleData(codec.getInputBuffer(i)!!, 0); if (sz < 0 || ex.sampleTime > (toS * S).toLong()) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true } else { codec.queueInputBuffer(i, 0, sz, ex.sampleTime, 0); ex.advance() } } }
                val o = codec.dequeueOutputBuffer(info, 5000)
                if (o >= 0) {
                    val sb = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val t0 = info.presentationTimeUs
                    if (t0 >= (fromS * S).toLong() && t0 <= (toS * S).toLong()) for (k in 0 until info.size / 2) { val v = sb.get(info.offset / 2 + k) / 32768.0; sum += v * v; n++ }
                    codec.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
            }
        } finally { codec.stop(); codec.release(); ex.release() }
        return if (n == 0L) 0.0 else sqrt(sum / n)
    }
    fun isRed(c: Int) = Color.red(c) > 200 && Color.green(c) < 90
    fun isGray(c: Int) = Color.red(c) in 140..230 && kotlin.math.abs(Color.red(c) - Color.green(c)) < 30 && kotlin.math.abs(Color.red(c) - Color.blue(c)) < 30
}
