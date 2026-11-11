package app.clipforge.core.timeline

import app.clipforge.core.model.US_PER_SEC
import kotlin.math.roundToLong

/**
 * Time-based timeline viewport. The scroll position is a *time* (startUs), not a pixel offset, so zooming and
 * scrolling never accumulate rounding error and all edits stay in the time domain.
 */
data class Viewport(val startUs: Long = 0L, val usPerPx: Double = 10_000.0) {
    init { require(usPerPx > 0) }

    fun timeToPx(us: Long): Float = ((us - startUs) / usPerPx).toFloat()
    fun pxToTime(px: Float): Long = startUs + (px * usPerPx).roundToLong()
    fun durationToPx(us: Long): Float = (us / usPerPx).toFloat()
    fun pxToDuration(px: Float): Long = (px * usPerPx).roundToLong()

    /** Zoom keeping the time under [anchorPx] stationary. [factor] > 1 zooms in. */
    fun zoomAround(anchorPx: Float, factor: Float): Viewport {
        val anchorTime = pxToTime(anchorPx)
        val newScale = (usPerPx / factor).coerceIn(MIN_US_PER_PX, MAX_US_PER_PX)
        val newStart = anchorTime - (anchorPx * newScale).roundToLong()
        return Viewport(newStart, newScale)
    }

    fun scrollByPx(dx: Float, maxStartUs: Long): Viewport =
        copy(startUs = (startUs + (dx * usPerPx).roundToLong()).coerceIn(-0L, maxStartUs.coerceAtLeast(0)))

    fun visibleEndUs(widthPx: Float) = pxToTime(widthPx)

    companion object {
        const val MIN_US_PER_PX = 500.0          // 0.5 ms / px  (very close zoom)
        const val MAX_US_PER_PX = 200_000.0      // 0.2 s / px
        fun fitting(totalUs: Long, widthPx: Float): Viewport =
            Viewport(0, (totalUs.coerceAtLeast(US_PER_SEC) / widthPx.coerceAtLeast(1f).toDouble()).coerceIn(MIN_US_PER_PX, MAX_US_PER_PX))
    }
}

/** Snapping: returns the closest snap point within [thresholdUs], or [t] unchanged. */
fun snapTime(t: Long, points: Collection<Long>, thresholdUs: Long): Long {
    var best = t; var bestD = thresholdUs + 1
    for (p in points) { val d = kotlin.math.abs(p - t); if (d < bestD) { bestD = d; best = p } }
    return if (bestD <= thresholdUs) best else t
}
