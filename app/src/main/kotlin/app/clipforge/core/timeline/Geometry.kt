package app.clipforge.core.timeline

import app.clipforge.core.model.*
import kotlin.math.roundToInt

data class OutputSize(val width: Int, val height: Int) {
    companion object {
        /** shortSide = 1080 means 1920×1080 for 16:9 and 1080×1920 for 9:16. Dimensions are rounded to even numbers. */
        fun of(aspect: AspectRatio, shortSide: Int): OutputSize {
            val r = aspect.ratio
            val (w, h) = if (r >= 1.0) (shortSide * r) to shortSide.toDouble() else shortSide.toDouble() to (shortSide / r)
            return OutputSize(even(w), even(h))
        }
        private fun even(v: Double) = ((v / 2.0).roundToInt() * 2).coerceAtLeast(2)
    }
}

/** What the encoder/device can do. Filled from MediaCodecList on device, faked in unit tests. */
data class EncoderCaps(val maxWidth: Int, val maxHeight: Int, val maxFps: Int, val hevc: Boolean, val maxBitrateKbps: Int = 100_000)

data class ExportCheck(val ok: Boolean, val issues: List<String>, val suggested: ExportSettings?)

object ExportValidator {
    val RESOLUTIONS = listOf(720, 1080, 1440, 2160)
    val FPS = listOf(24, 30, 60)

    fun validate(s: ExportSettings, aspect: AspectRatio, caps: EncoderCaps): ExportCheck {
        val issues = ArrayList<String>()
        var fixed = s
        val size = OutputSize.of(aspect, s.shortSide)
        fun fits(w: Int, h: Int) = (w <= caps.maxWidth && h <= caps.maxHeight) || (h <= caps.maxWidth && w <= caps.maxHeight)
        if (!fits(size.width, size.height)) {
            issues += "This device's ${s.codec.label} encoder supports up to ${caps.maxWidth}×${caps.maxHeight}; ${size.width}×${size.height} is too large."
            val best = RESOLUTIONS.filter { it < s.shortSide }.lastOrNull { val o = OutputSize.of(aspect, it); fits(o.width, o.height) } ?: 720
            fixed = fixed.copy(shortSide = best)
        }
        if (s.fps > caps.maxFps) { issues += "Encoder reports at most ${caps.maxFps} fps."; fixed = fixed.copy(fps = FPS.last { it <= caps.maxFps }) }
        if (s.codec == VideoCodec.H265 && !caps.hevc) { issues += "This device has no H.265 encoder."; fixed = fixed.copy(codec = VideoCodec.H264) }
        if (s.videoBitrateKbps !in 500..caps.maxBitrateKbps) { issues += "Bitrate must be 500–${caps.maxBitrateKbps} kbps."; fixed = fixed.copy(videoBitrateKbps = s.videoBitrateKbps.coerceIn(500, caps.maxBitrateKbps)) }
        return ExportCheck(issues.isEmpty(), issues, if (issues.isEmpty()) null else fixed)
    }

    /** Suggested bitrate (kbps) for a resolution/fps/codec; H.265 needs ~60% of H.264. */
    fun suggestedBitrateKbps(shortSide: Int, fps: Int, codec: VideoCodec): Int {
        val base = when (shortSide) { 720 -> 5000; 1080 -> 10000; 1440 -> 18000; else -> 35000 }
        val f = if (fps >= 60) 1.5 else if (fps <= 24) 0.85 else 1.0
        return (base * f * (if (codec == VideoCodec.H265) 0.6 else 1.0)).toInt()
    }

    fun estimatedSizeBytes(durationUs: Long, s: ExportSettings): Long =
        ((s.videoBitrateKbps + s.audioBitrateKbps) * 1000L / 8) * durationUs / US_PER_SEC

    /** Validates an exported file's measured properties against the timeline's expectation. */
    fun validateOutput(expectedUs: Long, actualUs: Long, hasVideo: Boolean, hasAudioExpected: Boolean, hasAudio: Boolean, sizeBytes: Long): List<String> {
        val problems = ArrayList<String>()
        if (sizeBytes <= 0) problems += "Output file is empty."
        if (!hasVideo) problems += "Output has no video track."
        if (hasAudioExpected && !hasAudio) problems += "Output is missing the audio track."
        val tol = maxOf(300_000L, expectedUs / 20)
        if (kotlin.math.abs(actualUs - expectedUs) > tol) problems += "Output duration ${actualUs / 1000} ms differs from timeline ${expectedUs / 1000} ms."
        return problems
    }
}
