package app.clipforge.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.clipforge.app.ClipForgeApp
import app.clipforge.app.aspectFromLabel
import app.clipforge.core.design.*
import app.clipforge.core.model.AspectRatio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun CreateProjectScreen(onBack: () -> Unit, onCreated: (String) -> Unit) {
    val c = (LocalContext.current.applicationContext as ClipForgeApp).container
    val scope = rememberCoroutineScope()
    val settings by c.settings.flow.collectAsState(app.clipforge.app.AppSettings())
    var name by remember { mutableStateOf("") }
    var aspect by remember(settings.defaultAspect) { mutableStateOf(aspectFromLabel(settings.defaultAspect)) }
    var cw by remember { mutableStateOf("21") }; var ch by remember { mutableStateOf("9") }
    var custom by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Cf.Bg).verticalScroll(rememberScrollState())) {
        CfTopBar("New project", onBack)
        OutlinedTextField(name, { name = it.take(60) }, label = { Text("Project name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(16.dp))
        SectionLabel("Aspect ratio")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AspectRatio.presets.forEach { a -> Pill(a.label, !custom && aspect.w == a.w && aspect.h == a.h) { custom = false; aspect = a } }
        }
        Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Custom", custom) { custom = true }
            if (custom) { OutlinedTextField(cw, { cw = it.filter(Char::isDigit).take(2) }, Modifier.width(72.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)); Text(":")
                OutlinedTextField(ch, { ch = it.filter(Char::isDigit).take(2) }, Modifier.width(72.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) }
        }
        val shown = if (custom) AspectRatio.custom(cw.toIntOrNull() ?: 16, ch.toIntOrNull() ?: 9) else aspect
        Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
            val r = shown.ratio.toFloat()
            Box(Modifier.then(if (r >= 1f) Modifier.width((150 * r).coerceAtMost(280f).dp).height((150 * r).coerceAtMost(280f).dp / r) else Modifier.height(150.dp).width(150.dp * r)).background(Cf.Panel2).border(1.dp, Cf.Accent), contentAlignment = Alignment.Center) { Text(shown.label, color = Cf.Accent) }
        }
        Text("You can change the ratio at any time in the editor. Export size is chosen on the export screen.", style = MaterialTheme.typography.bodySmall, color = Cf.Muted, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(24.dp))
        GradientButton(if (busy) "Creating…" else "Create project", enabled = !busy, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            busy = true
            scope.launch {
                val p = withContext(Dispatchers.IO) {
                    val n = name.trim().ifBlank { "Project ${c.store.list().size + 1}" }
                    c.store.create(n, shown).let { it.copy(export = it.export.copy(shortSide = settings.defaultShortSide, fps = settings.defaultFps, codec = settings.defaultCodec)).also { q -> c.store.save(q) } }
                }
                withContext(Dispatchers.Main) { onCreated(p.id) }
            }
        }
    }
}
