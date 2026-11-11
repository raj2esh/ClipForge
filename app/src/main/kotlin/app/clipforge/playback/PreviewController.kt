package app.clipforge.playback

import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import app.clipforge.core.model.Project
import app.clipforge.core.timeline.OutputSize
import app.clipforge.render.CompositionFactory
import app.clipforge.render.RenderPlan
import app.clipforge.render.RenderPlanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Live preview. Uses Media3 CompositionPlayer on the SAME [Composition] the exporter uses (only differences: lower "proxy"
 * canvas resolution, and no frame-rate limiter), so effects, transitions, speed, text and audio mix match the export.
 * Must be used from the main thread.
 */
@UnstableApi
class PreviewController(private val context: Context) {
    /**
     * A CompositionPlayer is created per composition: re-setting a composition on a used player left it stuck in BUFFERING on
     * device (verified), so every change builds a fresh player and the UI rebinds through [playerFlow].
     */
    private val _player = MutableStateFlow(newPlayer())
    val playerFlow: StateFlow<CompositionPlayer> = _player
    val player: CompositionPlayer get() = _player.value
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready
    var plan: RenderPlan? = null; private set
    private var lastSignature: Any? = null
    private var hasComposition = false

    private fun newPlayer(): CompositionPlayer {
        // Layered compositions (transitions, multiple video tracks, overlays) need the multi-input video graph; the default is single-input.
        val p = CompositionPlayer.Builder(context).setVideoGraphFactory(androidx.media3.effect.MultipleInputVideoGraph.Factory()).build()
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (p === _player.value) _playing.value = isPlaying }
            override fun onPlaybackStateChanged(state: Int) { if (p === _player.value) _ready.value = state == Player.STATE_READY || state == Player.STATE_ENDED }
            override fun onPlayerError(e: PlaybackException) { if (p === _player.value) _error.value = "Preview error: ${e.errorCodeName}${e.message?.let { m -> " – $m" } ?: ""}" }
        })
        return p
    }

    /** Rebuilds the composition for the current project, keeping the playback position. No-op if the render-relevant data is unchanged. */
    fun update(project: Project, previewShortSide: Int, positionUs: Long) {
        val canvas = OutputSize.of(project.aspect, previewShortSide)
        val newPlan = RenderPlanner.plan(project, canvas)
        val sig = listOf(project.tracks, project.assets, project.aspect, previewShortSide)
        if (sig == lastSignature) return
        lastSignature = sig
        plan = newPlan
        _error.value = null
        if (newPlan.isEmpty) { player.pause(); return }
        try {
            val comp = CompositionFactory.build(context, project, newPlan, fps = 30, mode = CompositionFactory.Mode.PREVIEW)
            val wasPlaying = player.isPlaying
            val old = _player.value
            val fresh = if (hasComposition) newPlayer() else old
            fresh.setComposition(comp, positionUs.coerceIn(0, (newPlan.durationUs - 1).coerceAtLeast(0)) / 1000)
            fresh.prepare()
            if (fresh !== old) { _player.value = fresh; old.release() }
            hasComposition = true
            _playing.value = false
            if (wasPlaying) fresh.play()
        } catch (e: Exception) { android.util.Log.e("CFPREVIEW", "build failed", e); _error.value = "Couldn't build preview: ${e.message ?: e.javaClass.simpleName}" }
    }

    /** Forces the next [update] to build a fresh player (used when the preview view is re-created, e.g. full screen). */
    fun invalidate() { lastSignature = null }

    val positionUs: Long get() = player.currentPosition * 1000
    fun play() { if (plan?.isEmpty == false) { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
    fun pause() = player.pause()
    fun seekToUs(us: Long) { player.seekTo((us / 1000).coerceAtLeast(0)) }
    fun release() { player.release() }
}
