package app.clipforge.render

/** Pure gain curve used by [GainFadeAudioProcessor] (unit tested without Android). */
object FadeGain {
    fun gainAt(tUs: Long, durationUs: Long, volume: Float, fadeInUs: Long, fadeOutUs: Long): Float {
        var g = volume
        if (fadeInUs > 0) g *= (tUs.toFloat() / fadeInUs).coerceIn(0f, 1f)
        if (fadeOutUs > 0 && durationUs > 0) g *= ((durationUs - tUs).toFloat() / fadeOutUs).coerceIn(0f, 1f)
        return g
    }
}
