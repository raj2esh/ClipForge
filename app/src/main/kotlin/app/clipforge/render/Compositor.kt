package app.clipforge.render

import android.util.Pair
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import app.clipforge.core.model.Clip

/** Time-varying overlay settings (alpha / scale / anchor / rotation) as an immutable value. */
@UnstableApi
class DynOverlaySettings(
    private val alpha: Float = 1f, private val sx: Float = 1f, private val sy: Float = 1f,
    private val ax: Float = 0f, private val ay: Float = 0f, private val rot: Float = 0f,
) : OverlaySettings {
    override fun getAlphaScale() = alpha
    override fun getScale(): Pair<Float, Float> = Pair(sx, sy)
    override fun getBackgroundFrameAnchor(): Pair<Float, Float> = Pair(ax, ay)
    override fun getRotationDegrees() = rot
}

/**
 * Places each video lane on the canvas for a given composition time: transition motion/alpha ([TransitionMath]) combined
 * with the active clip's own position / scale / opacity. Pure maths lives in [TransitionMath] and is unit tested.
 */
@UnstableApi
class PlanCompositor(private val plan: RenderPlan) : VideoCompositorSettings {
    private class Span(val start: Long, val end: Long, val clip: Clip)
    private val perLane: List<List<Span>> = plan.videoLanes.map { lane ->
        var t = 0L
        lane.entries.mapNotNull { e ->
            when (e) {
                is LaneEntry.Gap -> { t += e.durationUs; null }
                is LaneEntry.Item -> Span(t, t + e.clip.durationUs, e.clip).also { t += e.clip.durationUs }
            }
        }
    }

    override fun getOutputSize(inputSizes: MutableList<Size>): Size {
        return Size(plan.canvas.width, plan.canvas.height)
    }

    /** Input 0 is the background lane; inputs 1..n are the video lanes from top-most to bottom-most. */
    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        if (inputId == 0) return DynOverlaySettings()
        return laneSettings(plan.videoLanes.size - inputId, presentationTimeUs)   // input 1 = top-most lane
    }

    private fun laneSettings(lane: Int, presentationTimeUs: Long): OverlaySettings {
        val f = TransitionMath.laneFrame(plan.transitions, lane, presentationTimeUs)
        val clip = perLane.getOrNull(lane)?.firstOrNull { presentationTimeUs >= it.start && presentationTimeUs < it.end }?.clip
        val tr = clip?.transform
        val scale = tr?.scale ?: 1f
        return DynOverlaySettings(
            alpha = f.alpha * (tr?.opacity ?: 1f),
            sx = f.scaleX * scale, sy = f.scaleY * scale,
            ax = f.offsetX + (tr?.posX ?: 0f), ay = f.offsetY - (tr?.posY ?: 0f),
        )
    }
}
