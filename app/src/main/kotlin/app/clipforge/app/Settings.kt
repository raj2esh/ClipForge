package app.clipforge.app

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import app.clipforge.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ds by preferencesDataStore("clipforge_prefs")

data class AppSettings(
    val defaultAspect: String = "16:9",
    val defaultShortSide: Int = 1080,
    val defaultFps: Int = 30,
    val defaultCodec: VideoCodec = VideoCodec.H264,
    /** Preview proxy resolution (short side). Lower = smoother on mid-range phones. */
    val previewShortSide: Int = 540,
    val haptics: Boolean = true,
    val snapping: Boolean = true,
    val thumbnails: Boolean = true,
    val rippleDelete: Boolean = false,
    val onboardingDone: Boolean = false,
)

/** DataStore is used for simple app preferences only; projects live in JSON manifests. */
class SettingsRepository(private val context: Context) {
    private object K {
        val aspect = stringPreferencesKey("aspect"); val short = intPreferencesKey("short"); val fps = intPreferencesKey("fps")
        val codec = stringPreferencesKey("codec"); val preview = intPreferencesKey("preview"); val haptics = booleanPreferencesKey("haptics")
        val snap = booleanPreferencesKey("snap"); val thumbs = booleanPreferencesKey("thumbs"); val ripple = booleanPreferencesKey("ripple"); val onboarding = booleanPreferencesKey("onboarding")
    }
    val flow: Flow<AppSettings> = context.ds.data.map { p ->
        AppSettings(p[K.aspect] ?: "16:9", p[K.short] ?: 1080, p[K.fps] ?: 30, p[K.codec]?.let { runCatching { VideoCodec.valueOf(it) }.getOrNull() } ?: VideoCodec.H264,
            p[K.preview] ?: 540, p[K.haptics] ?: true, p[K.snap] ?: true, p[K.thumbs] ?: true, p[K.ripple] ?: false, p[K.onboarding] ?: false)
    }
    private val exportedKey = stringSetPreferencesKey("exported_ids")
    val exportedIds: Flow<Set<String>> = context.ds.data.map { it[exportedKey] ?: emptySet() }
    suspend fun markExported(id: String) = context.ds.edit { it[exportedKey] = (it[exportedKey] ?: emptySet()) + id }
    suspend fun update(f: (AppSettings) -> AppSettings) = context.ds.edit { p ->
        val cur = AppSettings(p[K.aspect] ?: "16:9", p[K.short] ?: 1080, p[K.fps] ?: 30, p[K.codec]?.let { runCatching { VideoCodec.valueOf(it) }.getOrNull() } ?: VideoCodec.H264,
            p[K.preview] ?: 540, p[K.haptics] ?: true, p[K.snap] ?: true, p[K.thumbs] ?: true, p[K.ripple] ?: false, p[K.onboarding] ?: false)
        val n = f(cur)
        p[K.aspect] = n.defaultAspect; p[K.short] = n.defaultShortSide; p[K.fps] = n.defaultFps; p[K.codec] = n.defaultCodec.name; p[K.preview] = n.previewShortSide
        p[K.haptics] = n.haptics; p[K.snap] = n.snapping; p[K.thumbs] = n.thumbnails; p[K.ripple] = n.rippleDelete; p[K.onboarding] = n.onboardingDone
    }
}

fun aspectFromLabel(label: String): AspectRatio = AspectRatio.presets.firstOrNull { it.label == label }
    ?: label.split(":").takeIf { it.size == 2 }?.let { (a, b) -> a.toIntOrNull()?.let { w -> b.toIntOrNull()?.let { h -> AspectRatio.custom(w, h) } } } ?: AspectRatio.R16_9
