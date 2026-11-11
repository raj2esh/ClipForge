package app.clipforge.feature.help

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.clipforge.core.design.*

/** Bundled, offline tutorial content. */
private val topics = listOf(
    "Getting started" to "1. Tap New project, choose an aspect ratio (16:9 landscape, 9:16 vertical, 1:1, 4:5, 4:3 or custom).\n2. Tap + in the editor and pick videos or photos. They are added to the end of the video track.\n3. Tap a clip to select it. Tap the empty timeline or the ruler to move the playhead. Press play to preview.\n4. Tap Export when you're happy.",
    "Trimming, splitting, moving" to "• Select a clip, then drag the white handles on its left/right edge to trim.\n• Put the playhead where you want a cut and tap Split.\n• Drag a selected clip to move it; it snaps to neighbouring edges (an orange guide appears). Drag it onto another track of the same kind to change layer.\n• Pinch the timeline to zoom; drag empty space to scroll.\n• Undo/Redo are in the top bar. A whole drag is a single undo step.",
    "Transitions" to "Select the second of two touching clips and open Transition. Crossfade, slide, wipe and zoom overlap the two clips, so the timeline gets shorter by the transition length. Fade from black / to black work on a single clip. If a transition isn't available the panel tells you why (for example, the clips don't touch).",
    "Speed" to "Speed 0.25x–2x presets or any value from 0.1x to 8x. 'Keep pitch' time-stretches the sound so voices keep their pitch; switch it off for a tape-style pitch change. Later clips shift to make room.",
    "Text and stickers" to "Tap Text to add a layer at the playhead. Choose font, colour, outline, shadow, background, rotation and position, plus enter/exit animations (fade, slide, scale, typewriter). Stickers are PNG/WebP images from your files. Drag the ends of the text clip to change how long it shows.",
    "Audio and voice-over" to "Add music from Add → Music. Select an audio clip to set volume, fades and position. Record a voice-over from Audio → mic button: the video plays while you talk, and the recording lands on an audio track at the playhead. 'Extract audio' copies a video's sound into its own clip (then mute the video clip).",
    "Colour & effects" to "Pick a look or adjust brightness, contrast, saturation, exposure, temperature, tint, sharpness, vignette, blur, fade and sepia. What you see in the preview is what the export renders.",
    "Exporting" to "Choose 720p–4K, 24/30/60 fps and H.264 (works everywhere) or H.265 (smaller files, newer players). The screen shows what your phone's encoder supports; unsupported options are marked ✕ and a compatible alternative is offered. Export continues in the background. The finished MP4 is saved to Movies/ClipForge and can be played or shared from the Done card.",
    "Missing files" to "ClipForge references your original files (it doesn't copy them) so projects stay small. If you move or delete a file, the editor shows a red banner: open Media and tap Relink to choose the replacement.",
    "Limits you should know" to "• Up to 4 video layers render at once (phone decoder limit); a track that uses transitions counts as two.\n• 4K and 60 fps depend on your phone's encoder — check Settings → This device's encoders.\n• Preview is a lower-resolution proxy; export uses the full chosen size.\n• Some formats (HEVC/MKV/MOV variants) only work if your phone can decode them; ClipForge tells you at import.",
)

@Composable
fun HelpScreen(onBack: () -> Unit) {
    var open by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().background(Cf.Bg).verticalScroll(rememberScrollState())) {
        CfTopBar("Help & tutorials", onBack)
        topics.forEachIndexed { i, (t, body) ->
            CfCard(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth(), onClick = { open = if (open == i) -1 else i }) {
                Text(t, style = MaterialTheme.typography.titleMedium)
                if (open == i) Text(body, style = MaterialTheme.typography.bodyMedium, color = Cf.Muted, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
