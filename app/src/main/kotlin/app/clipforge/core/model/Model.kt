package app.clipforge.core.model

import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/** All times in the project model are microseconds (Long). Never pixels. */
const val US_PER_SEC = 1_000_000L
const val MIN_CLIP_US = 100_000L          // 0.1 s
const val DEFAULT_IMAGE_US = 4 * US_PER_SEC
const val DEFAULT_TEXT_US = 3 * US_PER_SEC

@Serializable enum class MediaKind { VIDEO, IMAGE, AUDIO }
@Serializable enum class TrackKind { VIDEO, AUDIO, TEXT }
@Serializable enum class ClipType { VIDEO, IMAGE, AUDIO, TEXT, STICKER }

@Serializable
data class MediaAsset(
    val id: String,
    val kind: MediaKind,
    /** Content URI string (SAF, persisted) or file:// URI for app-private copies. */
    val uri: String,
    val displayName: String,
    val durationUs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val rotation: Int = 0,
    val frameRate: Float = 0f,
    val hasAudio: Boolean = false,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val mime: String? = null,
    val sizeBytes: Long = 0,
    /** True when the file is a private copy inside the project directory (stable, never needs relinking). */
    val isPrivateCopy: Boolean = false,
) {
    /** Display size after applying container rotation. */
    val displayWidth get() = if (rotation == 90 || rotation == 270) height else width
    val displayHeight get() = if (rotation == 90 || rotation == 270) width else height
}

@Serializable
enum class FitMode { FIT, FILL }

@Serializable
data class Transform(
    /** Crop as fractions (0..1) of the *source* frame removed from each side. */
    val cropLeft: Float = 0f, val cropTop: Float = 0f, val cropRight: Float = 0f, val cropBottom: Float = 0f,
    val rotationDeg: Float = 0f,
    val flipH: Boolean = false, val flipV: Boolean = false,
    /** Multiplier applied on top of FIT/FILL. */
    val scale: Float = 1f,
    /** Offset in normalised canvas units: -1..1 spans the whole canvas (0 = centred). */
    val posX: Float = 0f, val posY: Float = 0f,
    val fit: FitMode = FitMode.FIT,
    val opacity: Float = 1f,
) {
    val hasCrop get() = cropLeft > 0f || cropTop > 0f || cropRight > 0f || cropBottom > 0f
}

/** One parameter model shared by preview and export (single GLSL shader). All neutral at 0 / false. */
@Serializable
data class ColorAdjust(
    val brightness: Float = 0f,   // -1..1
    val contrast: Float = 0f,     // -1..1
    val saturation: Float = 0f,   // -1..1
    val exposure: Float = 0f,     // -2..2 stops
    val temperature: Float = 0f,  // -1 cool .. 1 warm
    val tint: Float = 0f,         // -1 green .. 1 magenta
    val sharpness: Float = 0f,    // 0..1
    val vignette: Float = 0f,     // 0..1
    val blur: Float = 0f,         // 0..1
    val fade: Float = 0f,         // 0..1 (lifted blacks)
    val grayscale: Boolean = false,
    val sepia: Float = 0f,        // 0..1
    val preset: String? = null,
) {
    val isNeutral get() = this == ColorAdjust() || this == ColorAdjust(preset = preset) && preset == null
}

@Serializable enum class TransitionType(val label: String, val overlaps: Boolean) {
    CUT("Cut", false),
    DISSOLVE("Crossfade", true),
    SLIDE_LEFT("Slide left", true),
    SLIDE_RIGHT("Slide right", true),
    WIPE("Wipe", true),
    ZOOM("Zoom", true),
    FADE_FROM_BLACK("Fade from black", false),
    FADE_TO_BLACK("Fade to black", false),
}

@Serializable
data class Transition(val type: TransitionType, val durationUs: Long)

@Serializable enum class TextAnim(val label: String) { NONE("None"), FADE("Fade"), SLIDE_UP("Slide"), SCALE("Scale"), TYPEWRITER("Typewriter") }
@Serializable enum class TextAlign { LEFT, CENTER, RIGHT }

@Serializable
data class TextLayer(
    val text: String = "Text",
    /** One of the bundled/system families in [Fonts]. */
    val font: String = "sans",
    /** Font size as a fraction of canvas height. */
    val sizeFrac: Float = 0.07f,
    val bold: Boolean = true,
    val italic: Boolean = false,
    val color: Int = 0xFFFFFFFF.toInt(),
    val align: TextAlign = TextAlign.CENTER,
    val letterSpacing: Float = 0f,         // em
    val shadow: Boolean = true,
    val outlineWidth: Float = 0f,          // fraction of font size
    val outlineColor: Int = 0xFF000000.toInt(),
    val background: Int = 0,               // ARGB, 0 = none
    val animIn: TextAnim = TextAnim.FADE,
    val animOut: TextAnim = TextAnim.FADE,
    val animDurUs: Long = 400_000,
)

@Serializable
data class Clip(
    val id: String,
    val type: ClipType,
    val assetId: String? = null,
    val startUs: Long,
    /** Source range at 1x. For IMAGE/TEXT/STICKER, sourceInUs = 0 and sourceOutUs is the nominal duration. */
    val sourceInUs: Long = 0,
    val sourceOutUs: Long,
    val speed: Double = 1.0,
    /** true = time-stretch audio (Sonic, pitch preserved); false = plain rate change (pitch follows speed). */
    val keepPitch: Boolean = true,
    val transform: Transform = Transform(),
    val adjust: ColorAdjust = ColorAdjust(),
    val volume: Float = 1f,
    val muted: Boolean = false,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
    val transitionIn: Transition? = null,
    /** Fade-to-black at the end of this clip. */
    val fadeToBlackUs: Long = 0,
    val text: TextLayer? = null,
    val label: String = "",
) {
    val durationUs: Long get() = ((sourceOutUs - sourceInUs) / speed).roundToLong().coerceAtLeast(1)
    val endUs: Long get() = startUs + durationUs
    /** Overlap (µs) shared with the previous clip, 0 when there is none. */
    val overlapUs: Long get() = transitionIn?.takeIf { it.type.overlaps }?.durationUs ?: 0L
    /** Start of the interval this clip exclusively "owns" (after its transition overlap). */
    val occupiedStartUs: Long get() = startUs + overlapUs
    val isVisual get() = type == ClipType.VIDEO || type == ClipType.IMAGE || type == ClipType.STICKER || type == ClipType.TEXT
    val isTimeStretchable get() = type == ClipType.VIDEO || type == ClipType.AUDIO
    fun contains(t: Long) = t >= startUs && t < endUs
}

@Serializable
data class Track(
    val id: String,
    val kind: TrackKind,
    val name: String,
    val visible: Boolean = true,   // VIDEO/TEXT: rendered; AUDIO: audible
    val locked: Boolean = false,
    val clips: List<Clip> = emptyList(),
) {
    val sortedClips get() = clips.sortedBy { it.startUs }
    val endUs get() = clips.maxOfOrNull { it.endUs } ?: 0L
}

@Serializable
data class AspectRatio(val w: Int, val h: Int, val label: String) {
    val ratio get() = w.toDouble() / h
    companion object {
        val R16_9 = AspectRatio(16, 9, "16:9")
        val R9_16 = AspectRatio(9, 16, "9:16")
        val R1_1 = AspectRatio(1, 1, "1:1")
        val R4_5 = AspectRatio(4, 5, "4:5")
        val R4_3 = AspectRatio(4, 3, "4:3")
        val presets = listOf(R16_9, R9_16, R1_1, R4_5, R4_3)
        fun custom(w: Int, h: Int) = AspectRatio(w.coerceIn(1, 64), h.coerceIn(1, 64), "$w:$h")
    }
}

@Serializable enum class VideoCodec(val label: String, val mime: String) { H264("H.264", "video/avc"), H265("H.265", "video/hevc") }

@Serializable
data class ExportSettings(
    /** Short-side resolution in pixels: 720, 1080, 1440, 2160. */
    val shortSide: Int = 1080,
    val fps: Int = 30,
    val codec: VideoCodec = VideoCodec.H264,
    val videoBitrateKbps: Int = 8000,
    val audioBitrateKbps: Int = 128,
)

@Serializable
data class Project(
    val schemaVersion: Int = 1,
    val id: String,
    val name: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val aspect: AspectRatio = AspectRatio.R16_9,
    val assets: List<MediaAsset> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val export: ExportSettings = ExportSettings(),
) {
    fun asset(id: String?) = assets.firstOrNull { it.id == id }
    fun track(id: String) = tracks.firstOrNull { it.id == id }
    fun trackOf(clipId: String) = tracks.firstOrNull { t -> t.clips.any { it.id == clipId } }
    fun clip(id: String) = tracks.firstNotNullOfOrNull { t -> t.clips.firstOrNull { it.id == id } }
    /** Project length: the end of the last visible clip. */
    val durationUs get() = tracks.filter { it.visible }.maxOfOrNull { it.endUs } ?: 0L
    val isEmpty get() = tracks.all { it.clips.isEmpty() }
}
