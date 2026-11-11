package app.clipforge.render

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * Per-clip volume + fade in/out, streaming (constant memory): processes whatever buffer Media3 hands us, tracking position
 * in the clip's *output* time. Placed after the speed stage so fades are in timeline time.
 */
@UnstableApi
class GainFadeAudioProcessor(
    private val volume: Float, private val fadeInUs: Long, private val fadeOutUs: Long, private val durationUs: Long,
) : BaseAudioProcessor() {
    private var frames = 0L

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) throw UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }
    override fun isActive() = super.isActive() && (volume != 1f || fadeInUs > 0 || fadeOutUs > 0)
    override fun onFlush() { frames = 0 }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val fmt = inputAudioFormat
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        val bpf = fmt.bytesPerFrame
        val ch = fmt.channelCount
        val nFrames = remaining / bpf
        for (i in 0 until nFrames) {
            val tUs = (frames + i) * 1_000_000L / fmt.sampleRate
            val g = FadeGain.gainAt(tUs, durationUs, volume, fadeInUs, fadeOutUs)
            for (c in 0 until ch) {
                if (fmt.encoding == C.ENCODING_PCM_16BIT) out.putShort((inputBuffer.getShort() * g).toInt().coerceIn(-32768, 32767).toShort())
                else out.putFloat((inputBuffer.getFloat() * g).coerceIn(-1f, 1f))
            }
        }
        frames += nFrames
        out.flip()
    }
}
