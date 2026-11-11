package app.clipforge.media

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.clipforge.core.common.newId
import app.clipforge.core.model.MediaAsset
import app.clipforge.core.model.MediaKind

sealed interface ProbeResult {
    data class Ok(val asset: MediaAsset, val warnings: List<String> = emptyList()) : ProbeResult
    data class Failed(val reason: String) : ProbeResult
}

/** Inspects media metadata: duration, size, rotation, frame rate, codecs, audio tracks. Never throws; corrupt files return Failed. */
class MediaProbe(private val context: Context) {
    fun probe(uri: Uri, displayName: String, privateCopy: Boolean = false): ProbeResult {
        val mime = context.contentResolver.getType(uri) ?: guessMime(displayName)
        return try {
            when {
                mime?.startsWith("image/") == true -> probeImage(uri, displayName, mime, privateCopy)
                mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true || mime == "application/mp4" || mime == "application/ogg" -> probeAv(uri, displayName, mime, privateCopy)
                else -> {
                    // Unknown mime: try as AV, then image.
                    val r = probeAv(uri, displayName, mime, privateCopy)
                    if (r is ProbeResult.Ok) r else probeImage(uri, displayName, mime, privateCopy)
                }
            }
        } catch (e: Exception) { ProbeResult.Failed("Can't read \"$displayName\": ${e.message ?: e.javaClass.simpleName}") }
    }

    private fun guessMime(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v" -> "video/mp4"; "mov" -> "video/quicktime"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "3gp" -> "video/3gpp"
        "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "webp" -> "image/webp"
        "wav" -> "audio/wav"; "mp3" -> "audio/mpeg"; "aac" -> "audio/aac"; "m4a" -> "audio/mp4"; "ogg", "oga" -> "audio/ogg"; "flac" -> "audio/flac"
        else -> null
    }

    private fun probeImage(uri: Uri, name: String, mime: String?, priv: Boolean): ProbeResult {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null in bounds-only mode, so "opened" must be tracked separately.
        var opened = false
        context.contentResolver.openInputStream(uri)?.use { opened = true; BitmapFactory.decodeStream(it, null, o) }
        if (!opened) return ProbeResult.Failed("Can't open \"$name\".")
        if (o.outWidth <= 0 || o.outHeight <= 0) return ProbeResult.Failed("\"$name\" is not a readable image (JPEG, PNG and WebP are supported).")
        val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        return ProbeResult.Ok(MediaAsset(newId("a"), MediaKind.IMAGE, uri.toString(), name, 0, o.outWidth, o.outHeight, 0, 0f, false, null, null, mime, size, priv))
    }

    private fun probeAv(uri: Uri, name: String, mime: String?, priv: Boolean): ProbeResult {
        val ex = MediaExtractor()
        val warnings = ArrayList<String>()
        try {
            ex.setDataSource(context, uri, null)
            var vFmt: MediaFormat? = null; var aFmt: MediaFormat? = null; var audioTracks = 0
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i); val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("video/") && vFmt == null) vFmt = f
                if (m.startsWith("audio/")) { audioTracks++; if (aFmt == null) aFmt = f }
            }
            if (vFmt == null && aFmt == null) return ProbeResult.Failed("\"$name\" has no playable video or audio track.")
            val r = MediaMetadataRetriever()
            val dur = try { r.setDataSource(context, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { r.release() }
            var durUs = dur * 1000
            if (durUs <= 0) durUs = listOfNotNull(vFmt, aFmt).maxOfOrNull { if (it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) else 0L } ?: 0L
            if (durUs <= 0) return ProbeResult.Failed("\"$name\" has no readable duration (file may be corrupted).")
            vFmt?.let { f ->
                val vm = f.getString(MediaFormat.KEY_MIME)!!
                if (!canDecode(f)) warnings += "This device may not be able to decode ${vm.removePrefix("video/")} video; preview/export may fail."
            }
            if (audioTracks > 1) warnings += "File has $audioTracks audio tracks; the first one is used."
            val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            val kind = if (vFmt != null) MediaKind.VIDEO else MediaKind.AUDIO
            val fps = vFmt?.takeIf { it.containsKey(MediaFormat.KEY_FRAME_RATE) }?.let { runCatching { it.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }.getOrElse { _ -> it.getFloat(MediaFormat.KEY_FRAME_RATE) } } ?: 0f
            val asset = MediaAsset(newId("a"), kind, uri.toString(), name, durUs,
                vFmt?.getInteger(MediaFormat.KEY_WIDTH) ?: 0, vFmt?.getInteger(MediaFormat.KEY_HEIGHT) ?: 0,
                vFmt?.takeIf { it.containsKey(MediaFormat.KEY_ROTATION) }?.getInteger(MediaFormat.KEY_ROTATION) ?: 0, fps,
                aFmt != null, vFmt?.getString(MediaFormat.KEY_MIME), aFmt?.getString(MediaFormat.KEY_MIME), mime, size, priv)
            return ProbeResult.Ok(asset, warnings)
        } finally { ex.release() }
    }

    private fun canDecode(f: MediaFormat) = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(f) != null
}
