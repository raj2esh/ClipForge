package app.clipforge.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import app.clipforge.core.model.ExportSettings
import app.clipforge.core.model.Project
import app.clipforge.core.storage.ProjectCodec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val projectName: String, val progress: Float) : ExportState
    data class Done(val file: File, val outcome: ExportOutcome.Success, val savedUri: Uri?, val projectName: String) : ExportState
    data class Failed(val message: String) : ExportState
}

@Serializable
internal data class ExportJob(val project: Project, val settings: ExportSettings)

/**
 * UI-process side of the export. The encode itself runs in [ExportService], a foreground service in its own `:export` process
 * that exits after every job. Isolation matters: on the MediaTek test phone, several consecutive exports inside ONE process
 * eventually wedged the hardware codec driver (every thread of the process froze). A fresh process per export avoids the
 * cumulative state, keeps a codec hang away from the UI process, and lets the export continue if the UI process is killed.
 */
@UnstableApi
class ExportManager(private val context: Context, private val scope: CoroutineScope, private val onExported: suspend (String) -> Unit = {}) {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state
    private var currentProject: String? = null
    private var currentName = ""
    private var lastProgressAt = 0L
    private var watchdog: Job? = null
    val isRunning get() = _state.value is ExportState.Running
    @Volatile private var serviceAlive = false
    private var byeSignal: CompletableDeferred<Unit>? = null
    private val tempDir get() = File(context.cacheDir, "exports").also { it.mkdirs() }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ExportService.ACTION_PROGRESS -> { lastProgressAt = System.currentTimeMillis(); if (isRunning) _state.value = ExportState.Running(currentName, i.getFloatExtra("p", 0f)) }
                ExportService.ACTION_DONE -> {
                    watchdog?.cancel()
                    val ok = ExportOutcome.Success(File(i.getStringExtra("file") ?: ""), i.getIntExtra("w", 0), i.getIntExtra("h", 0), i.getLongExtra("dur", 0), i.getLongExtra("size", 0),
                        i.getBooleanExtra("audio", false), i.getStringExtra("enc"), i.getStringArrayExtra("warn")?.toList() ?: emptyList())
                    val uri = i.getStringExtra("uri")?.let(Uri::parse)
                    scope.launch { currentProject?.let { onExported(it) }; _state.value = ExportState.Done(ok.file, ok, uri, currentName) }
                }
                ExportService.ACTION_FAILED -> { watchdog?.cancel(); _state.value = ExportState.Failed(i.getStringExtra("msg") ?: "Export failed.") }
                ExportService.ACTION_CANCELLED -> { watchdog?.cancel(); _state.value = ExportState.Idle }
                ExportService.ACTION_BYE -> { serviceAlive = false; byeSignal?.complete(Unit) }
            }
        }
    }
    init {
        val f = IntentFilter().apply { addAction(ExportService.ACTION_PROGRESS); addAction(ExportService.ACTION_DONE); addAction(ExportService.ACTION_FAILED); addAction(ExportService.ACTION_CANCELLED); addAction(ExportService.ACTION_BYE) }
        ContextCompat.registerReceiver(context, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun start(project: Project, settings: ExportSettings) {
        if (isRunning) return
        currentProject = project.id; currentName = project.name
        _state.value = ExportState.Running(project.name, 0f)
        lastProgressAt = System.currentTimeMillis()
        scope.launch {
            // The previous job's process exits right after reporting; a start intent must not race into that dying process.
            if (serviceAlive) { byeSignal = CompletableDeferred(); withTimeoutOrNull(4_000) { byeSignal!!.await() }; delay(400) }
            cleanTemp()
            val job = File(tempDir, "job_${System.currentTimeMillis()}.json")
            job.writeText(ProjectCodec.json.encodeToString(ExportJob.serializer(), ExportJob(project, settings)))
            serviceAlive = true; lastProgressAt = System.currentTimeMillis()
            ExportService.start(context, job)
        }
        // Watchdog: a codec that stops answering must surface as an error instead of a progress bar that never ends.
        watchdog?.cancel()
        watchdog = scope.launch {
            while (isActive) {
                delay(5_000)
                if (System.currentTimeMillis() - lastProgressAt > STALL_MS && isRunning) {
                    ExportService.cancel(context); cleanTemp()
                    _state.value = ExportState.Failed("The export stopped responding (the device's video codec stalled). Try again, or choose a lower resolution / H.264."); break
                }
            }
        }
    }

    fun cancel() { watchdog?.cancel(); ExportService.cancel(context); cleanTemp(); _state.value = ExportState.Idle }
    fun dismiss() { if (!isRunning) _state.value = ExportState.Idle }
    fun cleanTemp() { tempDir.listFiles()?.forEach { if (it.name.startsWith("job_") || it.name.endsWith(".mp4")) it.delete() } }
    companion object { const val STALL_MS = 60_000L }
}

/** Foreground service in the `:export` process (type mediaProcessing on API 35+, dataSync before). Runs ONE job, reports by broadcast, then the process exits. */
@UnstableApi
class ExportService : Service() {
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) { job?.cancel(); broadcast(ACTION_CANCELLED); finishProcess(); return START_NOT_STICKY }
        val jobFile = intent?.getStringExtra("job")?.let(::File) ?: run { finishProcess(); return START_NOT_STICKY }
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ensureChannel(this)
        try { ServiceCompat.startForeground(this, 77, notification(this, "Exporting", 0f), type) } catch (_: Exception) { /* notification/FGS denied: export still runs while visible */ }
        job = scope.launch {
            val engine = ExportEngine(applicationContext)
            try {
                val j = ProjectCodec.json.decodeFromString(ExportJob.serializer(), jobFile.readText())
                val r = engine.export(j.project, j.settings) { p -> broadcast(ACTION_PROGRESS) { putExtra("p", p) }; notifyProgress(j.project.name, p) }
                when (r) {
                    is ExportOutcome.Success -> {
                        val uri = engine.saveToGallery(r.file, j.project.name.replace(Regex("[^A-Za-z0-9 _-]"), "_") + "_" + System.currentTimeMillis() / 1000)
                        r.file.delete()
                        if (uri == null) broadcast(ACTION_FAILED) { putExtra("msg", "Exported, but saving to the gallery failed.") }
                        else { broadcast(ACTION_DONE) { putExtra("file", r.file.absolutePath); putExtra("w", r.width); putExtra("h", r.height); putExtra("dur", r.durationUs); putExtra("size", r.sizeBytes); putExtra("audio", r.hasAudio); putExtra("enc", r.encoderUsed); putExtra("warn", r.warnings.toTypedArray()); putExtra("uri", uri.toString()) }; doneNotification(j.project.name) }
                    }
                    is ExportOutcome.Failure -> broadcast(ACTION_FAILED) { putExtra("msg", r.message) }
                    ExportOutcome.Cancelled -> broadcast(ACTION_CANCELLED)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { broadcast(ACTION_FAILED) { putExtra("msg", "Export failed: ${e.message ?: e.javaClass.simpleName}") } }
            finally { jobFile.delete(); finishProcess() }
        }
        return START_NOT_STICKY
    }

    private fun broadcast(action: String, extras: Intent.() -> Unit = {}) = sendBroadcast(Intent(action).setPackage(packageName).apply(extras))
    private fun notifyProgress(name: String, p: Float) { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).runCatching { notify(77, notification(this@ExportService, "Exporting $name", p)) } }
    private fun doneNotification(name: String) {
        val open = PendingIntent.getActivity(this, 2, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
        runCatching { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(78, NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload_done).setContentTitle("Export finished").setContentText(name).setContentIntent(open).setAutoCancel(true).build()) }
    }
    /** Give pending broadcasts a moment to be delivered, then end the dedicated process (fresh codec state for the next export). */
    private fun finishProcess() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        Handler(Looper.getMainLooper()).postDelayed({ broadcast(ACTION_BYE); Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 300) }, 700)
    }

    companion object {
        const val ACTION_PROGRESS = "app.clipforge.EXPORT_PROGRESS"; const val ACTION_DONE = "app.clipforge.EXPORT_DONE"
        const val ACTION_FAILED = "app.clipforge.EXPORT_FAILED"; const val ACTION_CANCELLED = "app.clipforge.EXPORT_CANCELLED"
        const val ACTION_BYE = "app.clipforge.EXPORT_BYE"; const val ACTION_CANCEL = "app.clipforge.EXPORT_CANCEL"; const val CHANNEL = "export"
        fun start(c: Context, job: File) { ContextCompat.startForegroundService(c, Intent(c, ExportService::class.java).putExtra("job", job.absolutePath)) }
        fun cancel(c: Context) { runCatching { c.startService(Intent(c, ExportService::class.java).setAction(ACTION_CANCEL)) } }
        fun ensureChannel(c: Context) {
            if (Build.VERSION.SDK_INT >= 26) (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(CHANNEL, "Video export", NotificationManager.IMPORTANCE_LOW))
        }
        fun notification(c: Context, name: String, p: Float): Notification {
            val cancel = PendingIntent.getService(c, 1, Intent(c, ExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
            val open = PendingIntent.getActivity(c, 2, c.packageManager.getLaunchIntentForPackage(c.packageName), PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle(name)
                .setContentText("${(p * 100).toInt()}%").setProgress(100, (p * 100).toInt(), false).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(open).addAction(0, "Cancel", cancel).build()
        }
    }
}
