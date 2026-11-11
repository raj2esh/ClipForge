package app.clipforge.app

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.media3.common.util.UnstableApi
import app.clipforge.audio.VoiceRecorder
import app.clipforge.core.storage.ProjectStore
import app.clipforge.export.ExportManager
import app.clipforge.media.*
import app.clipforge.monetization.AdGateway
import app.clipforge.monetization.NoAds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** Hand-wired dependency container (no DI framework: fewer dependencies, easier to read). */
@UnstableApi
class Container(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store = ProjectStore(File(app.filesDir, "projects"))
    val settings = SettingsRepository(app)
    val thumbnails = ThumbnailCache(app)
    val waveforms = WaveformExtractor(app)
    val probe = MediaProbe(app)
    val importer = ImportManager(app, store, probe)
    val exportManager = ExportManager(app, appScope) { settings.markExported(it) }
    val ads: AdGateway = NoAds
    /** Media picked on Home ("quick import") that the editor should add once it has loaded. */
    val pendingImports = HashMap<String, List<android.net.Uri>>()
    fun newRecorder() = VoiceRecorder()
}

@UnstableApi
class ClipForgeApp : Application() {
    lateinit var container: Container
    override fun onCreate() {
        super.onCreate()
        container = Container(this)
        // The :export process must not wipe the in-flight job; only the main process cleans leftovers from a previous crash/kill.
        val proc = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName() else packageName
        if (proc == packageName) container.exportManager.cleanTemp()
    }
    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) container.thumbnails.trimMemory()   // graceful behaviour under memory pressure
    }
}
