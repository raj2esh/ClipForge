package app.clipforge.export

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import app.clipforge.core.model.VideoCodec
import app.clipforge.core.timeline.EncoderCaps

/** Reads what this device's encoders can actually do (documented in docs/EXPORT_PIPELINE.md). */
object DeviceCaps {
    data class EncoderInfo(val name: String, val hardware: Boolean, val caps: EncoderCaps)

    fun encoder(codec: VideoCodec): EncoderInfo? {
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(codec.mime, true) } }
        if (infos.isEmpty()) return null
        val best = infos.firstOrNull { it.isHardwareAcceleratedCompat() } ?: infos.first()
        val v = best.getCapabilitiesForType(codec.mime).videoCapabilities ?: return null
        val maxW = v.supportedWidths.upper; val maxH = v.supportedHeights.upper
        val fps = v.supportedFrameRates.upper.toInt()
        return EncoderInfo(best.name, best.isHardwareAcceleratedCompat(), EncoderCaps(maxW, maxH, fps, hevc = true, maxBitrateKbps = (v.bitrateRange.upper / 1000).coerceAtMost(200_000)))
    }

    /** Capability set for a codec; H.265 availability is reported for the *H.265* query regardless of the codec asked. */
    fun caps(codec: VideoCodec): EncoderCaps {
        val hevc = encoder(VideoCodec.H265) != null
        val e = encoder(codec)?.caps ?: return EncoderCaps(1920, 1080, 30, hevc)
        return e.copy(hevc = hevc)
    }

    fun supportsSize(codec: VideoCodec, w: Int, h: Int, fps: Int): Boolean {
        val info = encoder(codec) ?: return false
        val v = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.first { it.name == info.name }.getCapabilitiesForType(codec.mime).videoCapabilities ?: return false
        return v.isSizeSupported(w, h) && v.areSizeAndRateSupported(w, h, fps.toDouble())
    }

    /** isHardwareAccelerated/isSoftwareOnly need API 29; before that fall back to the well-known software codec name prefixes. */
    private fun MediaCodecInfo.isHardwareAcceleratedCompat(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 29) isHardwareAccelerated && !isSoftwareOnly
        else !(name.startsWith("OMX.google.") || name.startsWith("c2.android.") || name.contains(".sw.") || name.startsWith("OMX.SEC.sw."))
}
