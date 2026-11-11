package app.clipforge.core.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Ic { Play, Pause, Undo, Redo, Split, Trash, Copy, Speed, Text, Music, Mic, Sparkle, Transition, Transform, Aspect, Volume, Eye, EyeOff, Lock, Unlock,
    Plus, Back, Close, Check, Sliders, Share, Film, Image, Folder, Help, Home, Layers, Export, Fullscreen, StepBack, StepForward, Warning, Link, Grid, Stop, Edit }

/** Small self-drawn icon set (no extended-icons dependency; keeps the APK and build lean). 24-unit grid. */
@Composable
fun CfIcon(ic: Ic, tint: Color = Cf.Text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { draw(ic, tint) }
}

private fun DrawScope.draw(ic: Ic, c: Color) {
    val u = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val sw = 2f * u
    val st = Stroke(sw, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    fun line(a: Offset, b: Offset) = drawLine(c, a, b, sw, StrokeCap.Round)
    fun rrect(x: Float, y: Float, w: Float, h: Float, r: Float = 2f, fill: Boolean = false) =
        drawRoundRect(c, p(x, y), Size(w * u, h * u), CornerRadius(r * u), style = if (fill) Fill else st)
    fun path(fill: Boolean = false, f: Path.() -> Unit) = drawPath(Path().apply(f), c, style = if (fill) Fill else st)
    when (ic) {
        Ic.Play -> path(true) { moveTo(7f * u, 4f * u); lineTo(20f * u, 12f * u); lineTo(7f * u, 20f * u); close() }
        Ic.Pause -> { rrect(6f, 4f, 4f, 16f, 1f, true); rrect(14f, 4f, 4f, 16f, 1f, true) }
        Ic.Stop -> rrect(6f, 6f, 12f, 12f, 2f, true)
        Ic.Edit -> { path { moveTo(4f * u, 20f * u); lineTo(5f * u, 15f * u); lineTo(16f * u, 4f * u); lineTo(20f * u, 8f * u); lineTo(9f * u, 19f * u); close() }; line(p(14f, 6f), p(18f, 10f)) }
        Ic.Undo -> { path { moveTo(9f * u, 7f * u); lineTo(4f * u, 12f * u); lineTo(9f * u, 17f * u) }; path { moveTo(5f * u, 12f * u); lineTo(14f * u, 12f * u); cubicTo(18f * u, 12f * u, 20f * u, 14f * u, 20f * u, 17f * u) } }
        Ic.Redo -> { path { moveTo(15f * u, 7f * u); lineTo(20f * u, 12f * u); lineTo(15f * u, 17f * u) }; path { moveTo(19f * u, 12f * u); lineTo(10f * u, 12f * u); cubicTo(6f * u, 12f * u, 4f * u, 14f * u, 4f * u, 17f * u) } }
        Ic.Split -> { line(p(12f, 3f), p(12f, 21f)); path { moveTo(6f * u, 8f * u); lineTo(9f * u, 12f * u); lineTo(6f * u, 16f * u) }; path { moveTo(18f * u, 8f * u); lineTo(15f * u, 12f * u); lineTo(18f * u, 16f * u) } }
        Ic.Trash -> { line(p(4f, 7f), p(20f, 7f)); path { moveTo(6f * u, 7f * u); lineTo(7f * u, 20f * u); lineTo(17f * u, 20f * u); lineTo(18f * u, 7f * u) }; path { moveTo(9f * u, 7f * u); lineTo(9f * u, 4f * u); lineTo(15f * u, 4f * u); lineTo(15f * u, 7f * u) } }
        Ic.Copy -> { rrect(8f, 8f, 12f, 12f); path { moveTo(16f * u, 8f * u); lineTo(16f * u, 5f * u); quadraticTo(16f * u, 4f * u, 15f * u, 4f * u); lineTo(5f * u, 4f * u); quadraticTo(4f * u, 4f * u, 4f * u, 5f * u); lineTo(4f * u, 15f * u); quadraticTo(4f * u, 16f * u, 5f * u, 16f * u); lineTo(8f * u, 16f * u) } }
        Ic.Speed -> { drawArc(c, 180f, 180f, false, p(3f, 5f), Size(18f * u, 18f * u), style = st); line(p(12f, 14f), p(17f, 8f)); drawCircle(c, 1.6f * u, p(12f, 14f)) }
        Ic.Text -> { line(p(5f, 6f), p(19f, 6f)); line(p(12f, 6f), p(12f, 20f)); line(p(9f, 20f), p(15f, 20f)) }
        Ic.Music -> { line(p(9f, 18f), p(9f, 5f)); line(p(9f, 5f), p(19f, 3f)); line(p(19f, 3f), p(19f, 16f)); drawCircle(c, 3f * u, p(6.5f, 18f)); drawCircle(c, 3f * u, p(16.5f, 16f)) }
        Ic.Mic -> { rrect(9f, 3f, 6f, 11f, 3f); path { moveTo(5f * u, 11f * u); cubicTo(5f * u, 18f * u, 19f * u, 18f * u, 19f * u, 11f * u) }; line(p(12f, 17f), p(12f, 21f)) }
        Ic.Sparkle -> path(true) { moveTo(12f * u, 3f * u); lineTo(14f * u, 10f * u); lineTo(21f * u, 12f * u); lineTo(14f * u, 14f * u); lineTo(12f * u, 21f * u); lineTo(10f * u, 14f * u); lineTo(3f * u, 12f * u); lineTo(10f * u, 10f * u); close() }
        Ic.Transition -> { rrect(3f, 6f, 10f, 12f); rrect(11f, 6f, 10f, 12f) }
        Ic.Transform -> { path { moveTo(7f * u, 3f * u); lineTo(7f * u, 17f * u); lineTo(21f * u, 17f * u) }; path { moveTo(3f * u, 7f * u); lineTo(17f * u, 7f * u); lineTo(17f * u, 21f * u) } }
        Ic.Aspect -> { rrect(3f, 6f, 18f, 12f); path { moveTo(7f * u, 10f * u); lineTo(7f * u, 14f * u) }; line(p(7f, 10f), p(10f, 10f)) }
        Ic.Volume -> { path(true) { moveTo(4f * u, 9f * u); lineTo(8f * u, 9f * u); lineTo(13f * u, 5f * u); lineTo(13f * u, 19f * u); lineTo(8f * u, 15f * u); lineTo(4f * u, 15f * u); close() }; drawArc(c, -50f, 100f, false, p(9f, 7f), Size(10f * u, 10f * u), style = st) }
        Ic.Eye -> { path { moveTo(2f * u, 12f * u); cubicTo(6f * u, 5f * u, 18f * u, 5f * u, 22f * u, 12f * u); cubicTo(18f * u, 19f * u, 6f * u, 19f * u, 2f * u, 12f * u) }; drawCircle(c, 3f * u, p(12f, 12f), style = st) }
        Ic.EyeOff -> { path { moveTo(2f * u, 12f * u); cubicTo(6f * u, 5f * u, 18f * u, 5f * u, 22f * u, 12f * u); cubicTo(18f * u, 19f * u, 6f * u, 19f * u, 2f * u, 12f * u) }; line(p(4f, 20f), p(20f, 4f)) }
        Ic.Lock -> { rrect(5f, 11f, 14f, 10f); path { moveTo(8f * u, 11f * u); lineTo(8f * u, 8f * u); cubicTo(8f * u, 2f * u, 16f * u, 2f * u, 16f * u, 8f * u); lineTo(16f * u, 11f * u) } }
        Ic.Unlock -> { rrect(5f, 11f, 14f, 10f); path { moveTo(8f * u, 11f * u); lineTo(8f * u, 8f * u); cubicTo(8f * u, 2f * u, 16f * u, 2f * u, 16f * u, 6f * u) } }
        Ic.Plus -> { line(p(12f, 4f), p(12f, 20f)); line(p(4f, 12f), p(20f, 12f)) }
        Ic.Back -> { line(p(20f, 12f), p(5f, 12f)); path { moveTo(11f * u, 5f * u); lineTo(4f * u, 12f * u); lineTo(11f * u, 19f * u) } }
        Ic.Close -> { line(p(5f, 5f), p(19f, 19f)); line(p(19f, 5f), p(5f, 19f)) }
        Ic.Check -> path { moveTo(4f * u, 12f * u); lineTo(10f * u, 18f * u); lineTo(20f * u, 6f * u) }
        Ic.Sliders -> { line(p(4f, 7f), p(20f, 7f)); line(p(4f, 17f), p(20f, 17f)); drawCircle(c, 2.6f * u, p(9f, 7f)); drawCircle(c, 2.6f * u, p(15f, 17f)) }
        Ic.Share -> { path { moveTo(12f * u, 3f * u); lineTo(12f * u, 15f * u) }; path { moveTo(7f * u, 8f * u); lineTo(12f * u, 3f * u); lineTo(17f * u, 8f * u) }; path { moveTo(5f * u, 12f * u); lineTo(5f * u, 20f * u); lineTo(19f * u, 20f * u); lineTo(19f * u, 12f * u) } }
        Ic.Export -> { path { moveTo(12f * u, 15f * u); lineTo(12f * u, 3f * u) }; path { moveTo(7f * u, 8f * u); lineTo(12f * u, 3f * u); lineTo(17f * u, 8f * u) }; path { moveTo(4f * u, 15f * u); lineTo(4f * u, 20f * u); lineTo(20f * u, 20f * u); lineTo(20f * u, 15f * u) } }
        Ic.Film -> { rrect(3f, 4f, 18f, 16f); line(p(8f, 4f), p(8f, 20f)); line(p(16f, 4f), p(16f, 20f)); line(p(3f, 9f), p(8f, 9f)); line(p(3f, 15f), p(8f, 15f)); line(p(16f, 9f), p(21f, 9f)); line(p(16f, 15f), p(21f, 15f)) }
        Ic.Image -> { rrect(3f, 4f, 18f, 16f); path { moveTo(3f * u, 17f * u); lineTo(9f * u, 11f * u); lineTo(14f * u, 16f * u); lineTo(17f * u, 13f * u); lineTo(21f * u, 17f * u) }; drawCircle(c, 1.6f * u, p(16f, 8f)) }
        Ic.Folder -> path { moveTo(3f * u, 6f * u); lineTo(10f * u, 6f * u); lineTo(12f * u, 8f * u); lineTo(21f * u, 8f * u); lineTo(21f * u, 19f * u); lineTo(3f * u, 19f * u); close() }
        Ic.Help -> { drawCircle(c, 9f * u, p(12f, 12f), style = st); path { moveTo(9.5f * u, 9.5f * u); cubicTo(9.5f * u, 6f * u, 14.5f * u, 6f * u, 14.5f * u, 9.5f * u); cubicTo(14.5f * u, 12f * u, 12f * u, 12f * u, 12f * u, 14.5f * u) }; drawCircle(c, 1f * u, p(12f, 17.5f)) }
        Ic.Home -> path { moveTo(4f * u, 11f * u); lineTo(12f * u, 4f * u); lineTo(20f * u, 11f * u); lineTo(20f * u, 20f * u); lineTo(4f * u, 20f * u); close() }
        Ic.Layers -> { path { moveTo(12f * u, 3f * u); lineTo(21f * u, 8f * u); lineTo(12f * u, 13f * u); lineTo(3f * u, 8f * u); close() }; path { moveTo(3f * u, 13f * u); lineTo(12f * u, 18f * u); lineTo(21f * u, 13f * u) } }
        Ic.Fullscreen -> { path { moveTo(4f * u, 9f * u); lineTo(4f * u, 4f * u); lineTo(9f * u, 4f * u) }; path { moveTo(15f * u, 4f * u); lineTo(20f * u, 4f * u); lineTo(20f * u, 9f * u) }; path { moveTo(20f * u, 15f * u); lineTo(20f * u, 20f * u); lineTo(15f * u, 20f * u) }; path { moveTo(9f * u, 20f * u); lineTo(4f * u, 20f * u); lineTo(4f * u, 15f * u) } }
        Ic.StepBack -> { line(p(6f, 5f), p(6f, 19f)); path(true) { moveTo(19f * u, 5f * u); lineTo(9f * u, 12f * u); lineTo(19f * u, 19f * u); close() } }
        Ic.StepForward -> { line(p(18f, 5f), p(18f, 19f)); path(true) { moveTo(5f * u, 5f * u); lineTo(15f * u, 12f * u); lineTo(5f * u, 19f * u); close() } }
        Ic.Warning -> { path { moveTo(12f * u, 3f * u); lineTo(22f * u, 20f * u); lineTo(2f * u, 20f * u); close() }; line(p(12f, 9f), p(12f, 14f)); drawCircle(c, 1f * u, p(12f, 17f)) }
        Ic.Link -> { rrect(3f, 9f, 10f, 6f, 3f); rrect(11f, 9f, 10f, 6f, 3f) }
        Ic.Grid -> { rrect(4f, 4f, 7f, 7f); rrect(13f, 4f, 7f, 7f); rrect(4f, 13f, 7f, 7f); rrect(13f, 13f, 7f, 7f) }
    }
}
