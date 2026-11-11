package app.clipforge.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import app.clipforge.core.model.MediaAsset
import app.clipforge.core.storage.ProjectStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ImportOutcome(val asset: MediaAsset?, val error: String?, val warnings: List<String> = emptyList(), val source: String = "")

/**
 * Imports through the Storage Access Framework (no broad storage permission). Each URI gets a persisted read grant where the
 * provider allows it; otherwise (e.g. one-shot pickers) the file is copied into the project's private media folder, so the
 * project never silently loses access.
 */
class ImportManager(private val context: Context, private val store: ProjectStore, private val probe: MediaProbe = MediaProbe(context)) {

    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "media"

    suspend fun import(projectId: String, uris: List<Uri>): List<ImportOutcome> = withContext(Dispatchers.IO) { uris.map { importOne(projectId, it) } }

    private fun importOne(projectId: String, uri: Uri): ImportOutcome {
        val name = displayName(uri)
        var persisted = false
        if (uri.scheme == "content") {
            persisted = try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); true } catch (_: Exception) { false }
        }
        var useUri = uri; var priv = false
        if (uri.scheme == "content" && !persisted) {
            // No durable grant available: keep a private copy (stable across restarts).
            val dst = File(store.mediaDir(projectId), "${System.currentTimeMillis()}_${name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
            try { context.contentResolver.openInputStream(uri)?.use { i -> dst.outputStream().use { i.copyTo(it) } } ?: return ImportOutcome(null, "Can't open \"$name\".", source = name) }
            catch (e: Exception) { dst.delete(); return ImportOutcome(null, "Couldn't copy \"$name\": ${e.message}", source = name) }
            useUri = Uri.fromFile(dst); priv = true
        }
        return when (val r = probe.probe(useUri, name, priv)) {
            is ProbeResult.Ok -> ImportOutcome(r.asset, null, r.warnings, name)
            is ProbeResult.Failed -> { if (priv) File(useUri.path!!).delete(); ImportOutcome(null, r.reason, source = name) }
        }
    }

    /** Re-points an asset at a replacement file the user picked (missing-media relinking). Verifies it is readable first. */
    suspend fun relink(projectId: String, old: MediaAsset, uri: Uri): Pair<MediaAsset?, String?> = withContext(Dispatchers.IO) {
        val o = importOne(projectId, uri)
        val n = o.asset ?: return@withContext null to o.error
        if (n.kind != old.kind) return@withContext null to "Replacement must be the same kind of media (${old.kind.name.lowercase()})."
        if (old.durationUs > 0 && n.durationUs in 1 until old.durationUs) return@withContext null to "Replacement is shorter than the original; trimmed clips may no longer fit."
        old.copy(uri = n.uri, isPrivateCopy = n.isPrivateCopy, width = n.width, height = n.height, rotation = n.rotation, durationUs = if (n.durationUs > 0) n.durationUs else old.durationUs) to null
    }

    /** True when the asset's source can still be opened. */
    fun isAvailable(a: MediaAsset): Boolean = runCatching {
        val u = Uri.parse(a.uri)
        if (u.scheme == "file") File(u.path!!).exists() else context.contentResolver.openAssetFileDescriptor(u, "r")?.use { true } ?: false
    }.getOrDefault(false)
}
