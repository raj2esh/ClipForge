package app.clipforge.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import androidx.media3.common.MediaItem
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.*
import androidx.media3.transformer.*
import app.clipforge.core.model.*
import com.google.common.collect.ImmutableList

/**
 * Builds the Media3 [Composition] from a [RenderPlan]. THE single source of truth for both preview and export.
 * Differences between the two are limited to [Mode] (export applies the frame-rate limiter; preview skips it).
 */
@UnstableApi
object CompositionFactory {
    enum class Mode { PREVIEW, EXPORT }

    fun build(context: Context, project: Project, plan: RenderPlan, fps: Int, mode: Mode): Composition {
        val sequences = ArrayList<EditedMediaItemSequence>()
        // Media3's compositor is driven by its first (primary) input, so a background lane that spans the whole
        // timeline is always input 0 (a 16x16 black still: it never covers the real layers). Real video lanes are inputs 1..n.
        if (plan.hasVideo()) sequences += backgroundSequence(context, plan, fps)
        // Media3's compositor draws input 0 on TOP and later inputs beneath (verified on device), so the top-most layer goes first.
        for (lane in plan.videoLanes.reversed()) sequences += sequence(context, lane.entries, plan, fps, audioOnly = false)
        for (lane in plan.audioLanes) sequences += sequence(context, lane.entries, plan, fps, audioOnly = true)
        require(sequences.isNotEmpty()) { "Nothing to render" }

        val videoEffects = ArrayList<androidx.media3.common.Effect>()
        val overlays = ArrayList<TextureOverlay>()
        for (c in plan.overlays) when (c.type) {
            ClipType.TEXT -> overlays += TextClipOverlay(c, plan.canvas)
            ClipType.STICKER -> project.asset(c.assetId)?.let { overlays += StickerOverlay(c, context.contentResolver, Uri.parse(it.uri), plan.canvas) }
            else -> {}
        }
        if (overlays.isNotEmpty()) videoEffects += OverlayEffect(ImmutableList.copyOf(overlays))
        if (mode == Mode.EXPORT) videoEffects += FrameDropEffect.createDefaultFrameDropEffect(fps.toFloat())

        return Composition.Builder(sequences)
            .setVideoCompositorSettings(PlanCompositor(plan))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()
    }

    private fun backgroundSequence(context: Context, plan: RenderPlan, fps: Int): EditedMediaItemSequence {
        val file = File(context.cacheDir, "cf_black.png")
        if (!file.exists()) FileOutputStream(file).use { o -> Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }.compress(Bitmap.CompressFormat.PNG, 100, o) }
        val total = plan.durationUs.coerceAtLeast(100_000)
        val mi = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(total / 1000).build()
        val item = EditedMediaItem.Builder(mi).setDurationUs(total).setFrameRate(fps).setRemoveAudio(true).build()   // NOTE: no Presentation effect here – adding one made every secondary lane render black (verified on device)
        return EditedMediaItemSequence.Builder(setOf(androidx.media3.common.C.TRACK_TYPE_VIDEO)).addItem(item).build()
    }

    /** Video-lane gap: a fully transparent still. (A plain `addGap` at the start of a video lane made the whole lane vanish – verified on device.) */
    private fun transparentItem(context: Context, durationUs: Long, fps: Int): EditedMediaItem {
        val file = File(context.cacheDir, "cf_clear.png")
        if (!file.exists()) FileOutputStream(file).use { o -> Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, o) }
        val mi = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(maxOf(1L, durationUs / 1000)).build()
        return EditedMediaItem.Builder(mi).setDurationUs(durationUs).setFrameRate(fps).setRemoveAudio(true).build()
    }

    private fun sequence(context: Context, entries: List<LaneEntry>, plan: RenderPlan, fps: Int, audioOnly: Boolean): EditedMediaItemSequence {
        val b = EditedMediaItemSequence.Builder(if (audioOnly) setOf(androidx.media3.common.C.TRACK_TYPE_AUDIO) else setOf(androidx.media3.common.C.TRACK_TYPE_AUDIO, androidx.media3.common.C.TRACK_TYPE_VIDEO))
        for (e in entries) when (e) {
            is LaneEntry.Gap -> if (audioOnly) b.addGap(e.durationUs) else b.addItem(transparentItem(context, e.durationUs, fps))
            is LaneEntry.Item -> b.addItem(item(e, plan, fps, audioOnly))
        }
        return b.build()
    }

    fun item(e: LaneEntry.Item, plan: RenderPlan, fps: Int, audioOnly: Boolean): EditedMediaItem {
        val c = e.clip; val a = e.asset
        val isImage = c.type == ClipType.IMAGE
        val mi = MediaItem.Builder().setUri(a.uri).apply {
            if (isImage) setImageDurationMs(c.durationUs / 1000)
            else setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.sourceInUs / 1000).setEndPositionMs(c.sourceOutUs / 1000).build())
        }.build()
        val b = EditedMediaItem.Builder(mi)
        val audioProcs = ArrayList<androidx.media3.common.audio.AudioProcessor>()
        if (isImage) { b.setDurationUs(c.durationUs).setFrameRate(fps).setRemoveAudio(true) }
        else {
            // CompositionPlayer (preview) requires the unclipped source duration on every item; Transformer doesn't care.
            if (a.durationUs > 0) b.setDurationUs(a.durationUs)
            if (audioOnly) b.setRemoveVideo(true)
            if (c.muted || c.volume <= 0f) b.setRemoveAudio(true)
            if (c.speed != 1.0) {
                val s = c.speed.toFloat()
                b.setSpeed(SpeedParameters(object : SpeedProvider {
                    override fun getSpeed(timeUs: Long) = s
                    override fun getNextSpeedChangeTimeUs(timeUs: Long) = androidx.media3.common.C.TIME_UNSET
                }, c.keepPitch))
            }
            audioProcs += GainFadeAudioProcessor(c.volume, e.audioFadeInUs, e.audioFadeOutUs, c.durationUs)
        }
        val vfx = if (audioOnly) emptyList() else videoEffects(e, plan)
        return b.setEffects(Effects(audioProcs, vfx)).build()
    }

    /** crop → colour grade (+ fades, wipe) → flip/rotate → fit to canvas. Position/scale/opacity are applied by [PlanCompositor]. */
    fun videoEffects(e: LaneEntry.Item, plan: RenderPlan): List<androidx.media3.common.Effect> {
        val c = e.clip; val t = c.transform
        val fx = ArrayList<androidx.media3.common.Effect>()
        if (t.hasCrop) fx += Crop(-1f + 2f * t.cropLeft, 1f - 2f * t.cropRight, -1f + 2f * t.cropBottom, 1f - 2f * t.cropTop)
        val wipe = wipeSpec(e)
        fx += ColorGradeEffect(c.adjust, fadeInBlackUs = if (c.transitionIn?.type == TransitionType.FADE_FROM_BLACK) c.transitionIn.durationUs else 0L,
            fadeOutBlackUs = c.fadeToBlackUs, clipDurationUs = c.durationUs, wipe = wipe, clipStartUs = c.startUs)
        if (t.flipH || t.flipV || t.rotationDeg != 0f) {
            fx += ScaleAndRotateTransformation.Builder().setScale(if (t.flipH) -1f else 1f, if (t.flipV) -1f else 1f).setRotationDegrees(-t.rotationDeg).build()
        }
        fx += Presentation.createForWidthAndHeight(plan.canvas.width, plan.canvas.height, if (t.fit == FitMode.FILL) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT)
        return fx
    }

    /** The wipe mask lives in the shader of whichever of the two clips is on top (the compositor can't mask). */
    private fun wipeSpec(e: LaneEntry.Item): WipeSpec? {
        val c = e.clip
        if (e.wipeReveal) return WipeSpec(reveal = true, startUs = 0, durationUs = c.transitionIn!!.durationUs)
        if (e.wipeErase) return WipeSpec(reveal = false, startUs = c.durationUs - e.overlapOutUs, durationUs = e.overlapOutUs)
        return null
    }
}
