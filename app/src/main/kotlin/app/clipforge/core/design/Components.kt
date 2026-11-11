package app.clipforge.core.design

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun CfTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconBtn(Ic.Back, "Back", onClick = onBack) else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun IconBtn(ic: Ic, desc: String, enabled: Boolean = true, tint: Color = Cf.Text, size: Int = 22, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
        CfIcon(ic, if (enabled) tint else Cf.Muted.copy(alpha = 0.4f), size.dp)
    }
}

/** Vertical icon + label button used in the editor toolbars. */
@Composable
fun ToolBtn(ic: Ic, label: String, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val tint = if (!enabled) Cf.Muted.copy(alpha = 0.4f) else if (selected) Cf.Accent else Cf.Text
    Column(Modifier.widthIn(min = 56.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)
        .semantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally) {
        CfIcon(ic, tint, 22.dp)
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
fun Pill(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val hap = LocalHapticFeedback.current
    Box(Modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) Cf.Accent.copy(alpha = 0.18f) else Cf.Panel2)
        .border(1.dp, if (selected) Cf.Accent else Cf.Line, RoundedCornerShape(20.dp)).alpha(if (enabled) 1f else 0.4f)
        .clickable(enabled = enabled) { hap.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }.padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (selected) Cf.Accent else Cf.Text)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Cf.Muted, modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp))

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit, onDone: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.bodySmall, color = Cf.Text)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range,
            modifier = Modifier.height(32.dp).semantics { contentDescription = label },
            colors = SliderDefaults.colors(thumbColor = Cf.Accent, activeTrackColor = Cf.Accent, inactiveTrackColor = Cf.Line))
    }
}

@Composable
fun GradientButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(Cf.ExportBrush).alpha(if (enabled) 1f else 0.4f).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center) { Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium) }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(Cf.Panel2).border(1.dp, Cf.Line, RoundedCornerShape(22.dp)).alpha(if (enabled) 1f else 0.4f)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) { Text(text, style = MaterialTheme.typography.labelMedium) }
}

@Composable
fun CfCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val m = modifier.clip(RoundedCornerShape(12.dp)).background(Cf.Panel).border(1.dp, Cf.Line, RoundedCornerShape(12.dp))
    Column((if (onClick != null) m.clickable(onClick = onClick) else m).padding(12.dp), content = content)
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = Cf.Muted); Spacer(Modifier.height(16.dp)); action()
    }
}
