package app.clipforge.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.*
import app.clipforge.core.model.*
import app.clipforge.core.timeline.ExportValidator
import app.clipforge.core.timeline.OutputSize
import app.clipforge.render.CompositionFactory
import app.clipforge.render.RenderPlanner
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resume

sealed interface ExportOutcome {
    data class Success(val file: File, val width: Int, val height: Int, val durationUs: Long, val sizeBytes: Long, val hasAudio: Boolean, val encoderUsed: String?, val warnings: List<String>) : ExportOutcome
    data class Failure(val message: String, val cause: Throwable? = null) : ExportOutcome
    data object Cancelled : ExportOutcome
}

data class MeasuredOutput(val width: Int, val height: Int, val durationUs: Long, val hasVideo: Boolean, val hasAudio: Boolean, val sizeBytes: Long, val rotation: Int)

/** Measures an exported file with the platform's MediaMetadataRetriever (independent of Media3). */
fun inspectOutput(file: File): MeasuredOutput {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(file.absolutePath)
        fun i(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
        val rot = i(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
        val swap = rot == 90 || rot == 270            // report the *displayed* size
        val w = i(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val h = i(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        return MeasuredOutput(if (swap) h else w, if (swap) w else h,
            (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000,
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
            file.length(), i(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
    } finally { r.release() }
}

/**
 * Media3 Transformer export. The Composition comes from [CompositionFactory] — the same builder the preview uses.
 * Memory is bounded: Transformer streams decoder → GL → encoder frame by frame (no frame lists are held).
 */
@UnstableApi
class ExportEngine(private val context: Context) {
    val tempDir: File get() = File(context.cacheDir, "exports").also { it.mkdirs() }

    /** Removes leftover partial exports (called at app start and after every export). */
    fun cleanTemp(keep: File? = null) { tempDir.listFiles()?.forEach { if (it != keep) it.delete() } }

    suspend fun export(project: Project, settings: ExportSettings, onProgress: (Float) -> Unit): ExportOutcome = withContext(Dispatchers.Main) {
        val size = OutputSize.of(project.aspect, settings.shortSide)
        val plan = RenderPlanner.plan(project, size)
        if (plan.isEmpty) return@withContext ExportOutcome.Failure("Nothing to export — add a clip to the timeline first.")
        val out = File(tempDir, "export_${System.currentTimeMillis()}.mp4")
        val composition = try { CompositionFactory.build(context, project, plan, settings.fps, CompositionFactory.Mode.EXPORT) }
        catch (e: Exception) { return@withContext ExportOutcome.Failure("Couldn't build the composition: ${e.message}", e) }

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(settings.videoBitrateKbps * 1000).build())
            .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(settings.audioBitrateKbps * 1000).build())
            .setEnableFallback(false)   // never silently change resolution/codec: unsupported configs are rejected up-front
            .build()

        suspendCancellableCoroutine<ExportOutcome> { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(settings.codec.mime).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setPortraitEncodingEnabled(true)   // encode portrait frames upright instead of landscape + rotation flag (better player compatibility)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        val m = runCatching { inspectOutput(out) }.getOrNull()
                        if (m == null) { cont.resume(ExportOutcome.Failure("Export finished but the file can't be read back.")); return }
                        val problems = ExportValidator.validateOutput(plan.durationUs, m.durationUs, m.hasVideo || !plan.hasVideo(), plan.audioLanes.isNotEmpty() || plan.videoLanes.any { l -> l.entries.any { it is app.clipforge.render.LaneEntry.Item && it.asset.hasAudio && !it.clip.muted } }, m.hasAudio, m.sizeBytes)
                        if (problems.isNotEmpty()) cont.resume(ExportOutcome.Failure("Output validation failed: " + problems.joinToString(" "), null))
                        else cont.resume(ExportOutcome.Success(out, m.width, m.height, m.durationUs, m.sizeBytes, m.hasAudio, exportResult.videoEncoderName, plan.warnings))
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, e: ExportException) {
                        out.delete(); cont.resume(ExportOutcome.Failure(describe(e), e))
                    }
                }).build()
            transformer.start(composition, out.absolutePath)
            val handler = Handler(Looper.getMainLooper())
            val holder = ProgressHolder()
            val poll = object : Runnable { override fun run() {
                if (!cont.isActive) return
                val st = transformer.getProgress(holder)
                if (st != Transformer.PROGRESS_STATE_NOT_STARTED) onProgress(holder.progress / 100f)
                handler.postDelayed(this, 200)
            } }
            handler.post(poll)
            cont.invokeOnCancellation { handler.removeCallbacks(poll); Handler(Looper.getMainLooper()).post { transformer.cancel(); out.delete() } }
        }
    }

    private fun describe(e: ExportException): String = when (e.errorCode) {
        ExportException.ERROR_CODE_ENCODER_INIT_FAILED, ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED ->
            "This device's encoder rejected the settings (${e.errorCodeName}). Try a lower resolution, 30 fps, or H.264."
        ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, ExportException.ERROR_CODE_DECODER_INIT_FAILED ->
            "A clip uses a format this device can't decode (${e.errorCodeName})."
        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND, ExportException.ERROR_CODE_IO_NO_PERMISSION ->
            "A source file is missing or no longer accessible (${e.errorCodeName}). Open Assets to relink it."
        else -> "Export failed: ${e.errorCodeName}${e.message?.let { " – $it" } ?: ""}"
    }

    /** Publishes to Movies/ClipForge through MediaStore (no storage permission needed on any supported API level ≥ 29). */
    suspend fun saveToGallery(file: File, displayName: String): Uri? = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName.ifBlank { "ClipForge" } + ".mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ClipForge")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) { resolver.delete(uri, null, null); null }
    }
}
