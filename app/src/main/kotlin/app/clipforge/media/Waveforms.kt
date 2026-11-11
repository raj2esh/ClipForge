package app.clipforge.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.clipforge.core.model.MediaAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/** Peak envelope: one unsigned byte per [PEAK_MS] ms of source audio. */
class Waveform(val peaks: ByteArray) {
    fun peakAt(sourceUs: Long): Float { val i = (sourceUs / 1000 / PEAK_MS).toInt(); return if (i in peaks.indices) (peaks[i].toInt() and 0xFF) / 255f else 0f }
    /** Max peak over [fromUs, toUs). */
    fun maxIn(fromUs: Long, toUs: Long): Float {
        val a = (fromUs / 1000 / PEAK_MS).toInt().coerceIn(0, peaks.size); val b = ((toUs / 1000 + PEAK_MS - 1) / PEAK_MS).toInt().coerceIn(a, peaks.size)
        var m = 0; for (i in a until maxOf(b, minOf(a + 1, peaks.size))) m = maxOf(m, peaks[i].toInt() and 0xFF); return m / 255f
    }
    companion object { const val PEAK_MS = 20 }
}

/**
 * Streaming waveform extraction: decodes audio chunk by chunk with MediaCodec and keeps only a running peak per 20 ms, so memory
 * is O(duration / 20 ms) bytes regardless of file length (a 1-hour file is ~180 KB). Results are cached on disk per asset.
 */
class WaveformExtractor(private val context: Context) {
    private val dir = File(context.cacheDir, "waveforms").also { it.mkdirs() }
    private val mem = HashMap<String, Waveform>()

    suspend fun load(asset: MediaAsset): Waveform? {
        mem[asset.id]?.let { return it }
        val f = File(dir, "${asset.id}.pk")
        if (f.exists() && f.length() > 0) return Waveform(f.readBytes()).also { mem[asset.id] = it }
        val w = withContext(Dispatchers.IO) { runCatching { extract(Uri.parse(asset.uri)) }.getOrNull() } ?: return null
        f.writeBytes(w.peaks); mem[asset.id] = w
        return w
    }

    private suspend fun extract(uri: Uri): Waveform? {
        val ex = MediaExtractor(); ex.setDataSource(context, uri, null)
        var track = -1; var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break } }
        if (track < 0 || fmt == null) { ex.release(); return null }
        ex.selectTrack(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0); codec.start()
        var sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val out = java.io.ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var inDone = false; var outDone = false
        var curPeak = 0; var frameInBucket = 0L; var bucketFrames = sampleRate * Waveform.PEAK_MS / 1000
        try {
            while (!outDone) {
                coroutineContext.ensureActive()
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { val nf = codec.outputFormat; sampleRate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT); bucketFrames = sampleRate * Waveform.PEAK_MS / 1000 }
                    o >= 0 -> {
                        val sb = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val total = info.size / 2 / channels.coerceAtLeast(1)
                        for (fr in 0 until total) {
                            var m = 0
                            for (c in 0 until channels) { val s = kotlin.math.abs(sb.get(info.offset / 2 + fr * channels + c).toInt()); if (s > m) m = s }
                            if (m > curPeak) curPeak = m
                            if (++frameInBucket >= bucketFrames) { out.write((curPeak * 255 / 32768).coerceIn(0, 255)); curPeak = 0; frameInBucket = 0 }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    }
                }
            }
            if (frameInBucket > 0) out.write((curPeak * 255 / 32768).coerceIn(0, 255))
        } finally { runCatching { codec.stop() }; codec.release(); ex.release() }
        return Waveform(out.toByteArray())
    }
}
