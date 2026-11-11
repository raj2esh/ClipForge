package app.clipforge.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/** Copies the audio track of a video into an .m4a without re-encoding (lossless, instant). Works for AAC/other MP4-muxable audio. */
object AudioExtractor {
    /** Returns null with [error] set when the audio codec can't be stream-copied into MP4. */
    fun extract(context: Context, source: Uri, out: File): String? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, source, null)
            var track = -1
            for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
            if (track < 0) return "This clip has no audio track."
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val idx = try { muxer.addTrack(fmt) } catch (e: Exception) { muxer.release(); out.delete(); return "Audio codec ${fmt.getString(MediaFormat.KEY_MIME)} can't be copied to M4A." }
            muxer.start()
            val buf = ByteBuffer.allocate(256 * 1024); val info = MediaCodec.BufferInfo()
            while (true) {
                val n = ex.readSampleData(buf, 0); if (n < 0) break
                info.set(0, n, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(idx, buf, info); ex.advance()
            }
            muxer.stop(); muxer.release()
            return null
        } catch (e: Exception) { out.delete(); return "Extraction failed: ${e.message}" }
        finally { ex.release() }
    }
}
