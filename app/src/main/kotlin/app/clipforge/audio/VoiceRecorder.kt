package app.clipforge.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Streams microphone PCM straight to a WAV file (constant memory). The caller must hold RECORD_AUDIO. */
class VoiceRecorder {
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var file: File? = null
    @Volatile private var bytes = 0L
    @Volatile var level = 0f; private set
    val isRecording get() = running
    val elapsedUs get() = bytes / 2 * 1_000_000L / SAMPLE_RATE

    @SuppressLint("MissingPermission")
    fun start(out: File): Boolean {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val r = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        file = out; rec = r; bytes = 0; running = true
        val raf = RandomAccessFile(out, "rw"); raf.setLength(0); raf.write(ByteArray(44))
        r.startRecording()
        thread = Thread {
            val buf = ByteArray(min)
            try {
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n > 0) {
                        raf.write(buf, 0, n); bytes += n
                        var peak = 0; var i = 0; while (i + 1 < n) { val s = kotlin.math.abs((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)); if (s > peak) peak = s; i += 2 }
                        level = peak / 32768f
                    }
                }
            } finally { writeHeader(raf, bytes); raf.close() }
        }.also { it.name = "cf-voice"; it.start() }
        return true
    }

    /** Stops and returns the recorded file, or null if nothing was captured. */
    fun stop(): File? {
        if (!running) return null
        running = false; thread?.join(2000)
        runCatching { rec?.stop() }; rec?.release(); rec = null; level = 0f
        return file?.takeIf { bytes > 0 }
    }

    private fun writeHeader(raf: RandomAccessFile, dataBytes: Long) {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(dataBytes.toInt())
        raf.seek(0); raf.write(h.array())
    }
    companion object { const val SAMPLE_RATE = 44100 }
}
