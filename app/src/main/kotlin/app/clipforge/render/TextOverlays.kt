package app.clipforge.render

import android.content.ContentResolver
import android.graphics.*
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import app.clipforge.core.model.*
import app.clipforge.core.timeline.OutputSize
import kotlin.math.roundToInt

/** Font families. These map to Android's bundled system fonts (Roboto/Noto/Droid, Apache-2.0) – no third-party font files are shipped. */
object Fonts {
    val families = linkedMapOf("sans" to "Sans", "serif" to "Serif", "mono" to "Mono", "condensed" to "Condensed", "casual" to "Casual", "cursive" to "Script")
    fun typeface(key: String, bold: Boolean, italic: Boolean): Typeface {
        val name = when (key) { "serif" -> "serif"; "mono" -> "monospace"; "condensed" -> "sans-serif-condensed"; "casual" -> "casual"; "cursive" -> "cursive"; else -> "sans-serif" }
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        return Typeface.create(Typeface.create(name, Typeface.NORMAL), style)
    }
}

/** Draws a [TextLayer] to a bitmap at *canvas pixel scale*, so 1 bitmap px == 1 output px. Used by preview and export alike. */
object TextRenderer {
    fun render(l: TextLayer, canvas: OutputSize, visibleChars: Int = Int.MAX_VALUE): Bitmap {
        val full = l.text
        val text = if (visibleChars >= full.length) full else full.take(visibleChars)
        val sizePx = (l.sizeFrac * canvas.height).coerceAtLeast(8f)
        val maxW = (canvas.width * 0.9f).toInt()
        val tf = Fonts.typeface(l.font, l.bold, l.italic)
        fun paint(stroke: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf; textSize = sizePx; letterSpacing = l.letterSpacing
            if (stroke) { style = Paint.Style.STROKE; strokeWidth = (l.outlineWidth * sizePx).coerceAtLeast(1f); color = l.outlineColor; strokeJoin = Paint.Join.ROUND }
            else { color = l.color; if (l.shadow) setShadowLayer(sizePx * 0.08f, sizePx * 0.04f, sizePx * 0.05f, 0xAA000000.toInt()) }
        }
        val measure = paint(false)
        // Layout is built from the full string so the box doesn't jump while the typewriter reveals characters.
        val align = when (l.align) { TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL; TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER; TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE }
        fun layout(s: CharSequence, p: TextPaint, w: Int) = StaticLayout.Builder.obtain(s, 0, s.length, p, w).setAlignment(align).setIncludePad(false).build()
        val probe = layout(full.ifEmpty { " " }, measure, maxW)
        var textW = 0f; for (i in 0 until probe.lineCount) textW = maxOf(textW, probe.getLineWidth(i))
        val boxW = (kotlin.math.ceil(textW).toInt() + 2).coerceAtLeast(1); val pad = if (l.background != 0) (sizePx * 0.3f).toInt() else 0
        val margin = (sizePx * 0.25f + l.outlineWidth * sizePx).toInt()
        val bw = boxW + 2 * (pad + margin); val bh = probe.height + 2 * (pad + margin)
        val bmp = Bitmap.createBitmap(bw.coerceAtLeast(2), bh.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (l.background != 0) c.drawRoundRect(RectF(margin.toFloat(), margin.toFloat(), (bw - margin).toFloat(), (bh - margin).toFloat()), sizePx * 0.2f, sizePx * 0.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.background })
        c.translate((margin + pad).toFloat(), (margin + pad).toFloat())
        val shown = text.ifEmpty { "" }
        if (shown.isNotEmpty()) {
            if (l.outlineWidth > 0f) layout(shown, paint(true), boxW).draw(c)
            layout(shown, paint(false), boxW).draw(c)
        }
        return bmp
    }
}

/** Pure animation maths for text/sticker overlays (unit tested). */
data class OverlayFrame(val alpha: Float, val scale: Float, val dy: Float, val visibleFraction: Float)

object OverlayAnim {
    /** [tUs] is composition time; the clip spans [startUs, endUs). Outside it the overlay is fully transparent. */
    fun at(tUs: Long, startUs: Long, endUs: Long, inAnim: TextAnim, outAnim: TextAnim, animUs: Long): OverlayFrame {
        if (tUs < startUs || tUs >= endUs) return OverlayFrame(0f, 1f, 0f, 0f)
        val d = animUs.coerceAtMost((endUs - startUs) / 2).coerceAtLeast(1)
        val pin = ((tUs - startUs).toFloat() / d).coerceIn(0f, 1f)
        val pout = ((endUs - tUs).toFloat() / d).coerceIn(0f, 1f)
        var alpha = 1f; var scale = 1f; var dy = 0f; var vis = 1f
        fun apply(a: TextAnim, p: Float, entering: Boolean) {
            when (a) {
                TextAnim.NONE -> {}
                TextAnim.FADE -> alpha *= p
                TextAnim.SLIDE_UP -> { alpha *= p; dy += (1f - p) * 0.12f * (if (entering) -1f else 1f) }
                TextAnim.SCALE -> { alpha *= p; scale *= 0.5f + 0.5f * p }
                TextAnim.TYPEWRITER -> if (entering) vis = p else alpha *= p
            }
        }
        apply(inAnim, pin, true); apply(outAnim, pout, false)
        return OverlayFrame(alpha, scale, dy, vis)
    }
}

/** A text clip rendered as a time-varying bitmap overlay on the composited output. */
@UnstableApi
class TextClipOverlay(private val clip: Clip, private val canvas: OutputSize) : BitmapOverlay() {
    private val layer = clip.text!!
    private val transparent = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    private var cachedKey = -2
    private var cached: Bitmap = transparent

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val f = OverlayAnim.at(presentationTimeUs, clip.startUs, clip.endUs, layer.animIn, layer.animOut, layer.animDurUs)
        if (f.alpha <= 0f) return transparent
        val n = layer.text.length
        val chars = if (layer.animIn == TextAnim.TYPEWRITER) (f.visibleFraction * n).roundToInt().coerceIn(0, n) else n
        if (chars != cachedKey) { cached = TextRenderer.render(layer, canvas, chars); cachedKey = chars }
        return cached
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val f = OverlayAnim.at(presentationTimeUs, clip.startUs, clip.endUs, layer.animIn, layer.animOut, layer.animDurUs)
        val t = clip.transform
        return DynOverlaySettings(f.alpha * t.opacity, t.scale * f.scale, t.scale * f.scale, t.posX, -(t.posY + f.dy * 2f), t.rotationDeg)
    }
}

/** Image/sticker clip drawn above the video. The bitmap is decoded once, down-sampled to the canvas. */
@UnstableApi
class StickerOverlay(private val clip: Clip, resolver: ContentResolver, uri: Uri, private val canvas: OutputSize) : BitmapOverlay() {
    private val bmp: Bitmap = decode(resolver, uri, canvas)
    override fun getBitmap(presentationTimeUs: Long): Bitmap = bmp
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val on = presentationTimeUs >= clip.startUs && presentationTimeUs < clip.endUs
        val t = clip.transform
        return DynOverlaySettings(if (on) t.opacity else 0f, t.scale, t.scale, t.posX, -t.posY, t.rotationDeg)
    }
    private companion object {
        fun decode(r: ContentResolver, uri: Uri, canvas: OutputSize): Bitmap {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            val target = canvas.height / 2
            while (opts.outHeight / (sample * 2) >= target && opts.outWidth / (sample * 2) >= target) sample *= 2
            val real = BitmapFactory.Options().apply { inSampleSize = sample }
            val b = r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, real) } ?: error("cannot decode sticker")
            val s = minOf(1f, target.toFloat() / maxOf(b.width, b.height))
            return if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true) else b
        }
    }
}
