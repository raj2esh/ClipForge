package app.clipforge.core.storage

import app.clipforge.core.common.newId
import app.clipforge.core.model.*
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

object ProjectCodec {
    const val CURRENT_SCHEMA = 1
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true; coerceInputValues = true }

    fun encode(p: Project): String = json.encodeToString(Project.serializer(), p.copy(schemaVersion = CURRENT_SCHEMA))

    /** Decodes and validates. Throws on malformed JSON or an unsupported (newer) schema. */
    fun decode(text: String): Project {
        val p = json.decodeFromString(Project.serializer(), text)
        require(p.schemaVersion <= CURRENT_SCHEMA) { "Project was saved by a newer ClipForge (schema ${p.schemaVersion})" }
        require(p.id.isNotBlank()) { "Project has no id" }
        return p
    }
}

data class ProjectSummary(
    val id: String, val name: String, val modifiedAt: Long, val durationUs: Long, val clipCount: Int,
    val aspect: AspectRatio, val firstAssetUri: String?, val corrupted: Boolean = false,
)

/**
 * Local JSON project store (no database): `<root>/<projectId>/project.json` (+ `.bak`), media copies in `media/`.
 * Writes are atomic (temp file → fsync → rename) and the previous version is kept as a backup, so a crash
 * during save can never leave a half-written manifest.
 */
class ProjectStore(private val root: File) {
    init { root.mkdirs() }

    fun dir(id: String) = File(root, id).also { require(!id.contains('/') && !id.contains("..")) { "bad id" } }
    fun mediaDir(id: String) = File(dir(id), "media").also { it.mkdirs() }
    private fun manifest(id: String) = File(dir(id), "project.json")
    private fun backup(id: String) = File(dir(id), "project.json.bak")

    fun create(name: String, aspect: AspectRatio = AspectRatio.R16_9, now: Long = System.currentTimeMillis()): Project {
        val p = Project(
            id = newId("p"), name = name, createdAt = now, modifiedAt = now, aspect = aspect,
            tracks = listOf(Track(newId("t"), TrackKind.VIDEO, "Video 1"), Track(newId("t"), TrackKind.AUDIO, "Music"), Track(newId("t"), TrackKind.TEXT, "Text 1")),
        )
        save(p); return p
    }

    @Synchronized fun save(p: Project) {
        val dir = dir(p.id).also { it.mkdirs() }
        val tmp = File(dir, "project.json.tmp")
        FileOutputStream(tmp).use { it.write(ProjectCodec.encode(p).toByteArray()); it.fd.sync() }
        val cur = manifest(p.id)
        // Only promote the current manifest to .bak if it is itself valid (don't overwrite a good backup with garbage).
        if (cur.exists() && runCatching { ProjectCodec.decode(cur.readText()) }.isSuccess) cur.copyTo(backup(p.id), overwrite = true)
        if (!tmp.renameTo(cur)) { tmp.copyTo(cur, overwrite = true); tmp.delete() }
    }

    sealed interface LoadResult {
        data class Ok(val project: Project, val recoveredFromBackup: Boolean = false) : LoadResult
        data class Corrupt(val id: String, val reason: String) : LoadResult
        data class Missing(val id: String) : LoadResult
    }

    fun load(id: String): LoadResult {
        val m = manifest(id)
        if (!m.exists() && !backup(id).exists()) return LoadResult.Missing(id)
        val first = runCatching { ProjectCodec.decode(m.readText()) }
        first.getOrNull()?.let { return LoadResult.Ok(it) }
        val b = backup(id)
        if (b.exists()) runCatching { ProjectCodec.decode(b.readText()) }.getOrNull()?.let { rec ->
            // Preserve the broken file for inspection and restore the backup.
            if (m.exists()) m.copyTo(File(dir(id), "project.json.corrupt"), overwrite = true)
            b.copyTo(m, overwrite = true)
            return LoadResult.Ok(rec, recoveredFromBackup = true)
        }
        return LoadResult.Corrupt(id, first.exceptionOrNull()?.message ?: "unreadable")
    }

    fun list(): List<ProjectSummary> = (root.listFiles { f -> f.isDirectory } ?: emptyArray()).mapNotNull { d ->
        when (val r = load(d.name)) {
            is LoadResult.Ok -> r.project.let { p ->
                ProjectSummary(p.id, p.name, p.modifiedAt, p.durationUs, p.tracks.sumOf { it.clips.size }, p.aspect,
                    p.tracks.filter { it.kind == TrackKind.VIDEO }.flatMap { it.sortedClips }.firstOrNull()?.assetId?.let { a -> p.asset(a)?.uri })
            }
            is LoadResult.Corrupt -> ProjectSummary(d.name, "Unreadable project (${d.name.take(6)})", d.lastModified(), 0, 0, AspectRatio.R16_9, null, corrupted = true)
            is LoadResult.Missing -> null
        }
    }.sortedByDescending { it.modifiedAt }

    fun rename(id: String, name: String): Boolean {
        val p = (load(id) as? LoadResult.Ok)?.project ?: return false
        save(p.copy(name = name.trim().ifBlank { p.name }, modifiedAt = System.currentTimeMillis())); return true
    }

    fun duplicate(id: String): Project? {
        val p = (load(id) as? LoadResult.Ok)?.project ?: return null
        val newIdStr = newId("p")
        val copy = p.copy(id = newIdStr, name = p.name + " copy", createdAt = System.currentTimeMillis(), modifiedAt = System.currentTimeMillis(),
            assets = p.assets.map { a ->
                if (!a.isPrivateCopy) a else {
                    val src = File(java.net.URI(a.uri)); val dst = File(mediaDir(newIdStr), src.name)
                    if (src.exists()) src.copyTo(dst, overwrite = true)
                    a.copy(uri = dst.toURI().toString())
                }
            })
        save(copy); return copy
    }

    fun delete(id: String): Boolean = dir(id).let { it.exists() && it.deleteRecursively() }
}
