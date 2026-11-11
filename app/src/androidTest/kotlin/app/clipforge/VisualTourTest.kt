package app.clipforge

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.clipforge.TestKit.A
import app.clipforge.TestKit.B
import app.clipforge.TestKit.IMG
import app.clipforge.TestKit.M
import app.clipforge.TestKit.add
import app.clipforge.TestKit.vc
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.model.*
import app.clipforge.core.timeline.TimelineOps
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Walks every screen and editor panel with a rich project and saves screenshots (files/shots/tour_*.png) for visual inspection. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class VisualTourTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val container get() = (inst.targetContext.applicationContext as ClipForgeApp).container
    private val density get() = inst.targetContext.resources.displayMetrics.density
    private val dir = File(inst.targetContext.filesDir, "shots").also { it.mkdirs() }
    private lateinit var project: Project

    private fun shot(name: String) { rule.waitForIdle(); Thread.sleep(500); inst.uiAutomation.takeScreenshot()?.let { b -> File(dir, "tour_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    private fun tool(label: String) { val n = rule.onNodeWithContentDescription(label); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }
    private fun done() { rule.onAllNodesWithContentDescription("Done")[0].performClick(); rule.waitForIdle() }
    private fun tap(fx: Double, rowCenterDp: Double) = rule.onNodeWithContentDescription("Timeline").performTouchInput { click(Offset((width * fx).toFloat(), (rowCenterDp * density).toFloat())) }

    @Before fun setUp() {
        container.store.list().forEach { container.store.delete(it.id) }
        var p = container.store.create("Summer Trip", AspectRatio.R16_9)
        p = p.copy(assets = listOf(A, B, IMG, M), export = ExportSettings(1080, 30, VideoCodec.H264, 8000))
        val v = p.tracks.first { it.kind == TrackKind.VIDEO }.id; val a = p.tracks.first { it.kind == TrackKind.AUDIO }.id; val t = p.tracks.first { it.kind == TrackKind.TEXT }.id
        p = add(p, v, vc("c1", A, 0.0, 0.0, 6.0)); p = add(p, v, vc("c2", B, 0.0, 0.0, 5.0).copy(adjust = ColorAdjust(saturation = .3f, vignette = .3f, preset = "Cinematic")))
        p = add(p, v, Clip("im", ClipType.IMAGE, IMG.id, 0, 0, 3 * S)); p = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, S))
        p = add(p, a, Clip("m", ClipType.AUDIO, M.id, 0, 0, 12 * S, volume = .8f, fadeOutUs = 2 * S))
        p = add(p, t, Clip("tx", ClipType.TEXT, null, 0, 0, 4 * S, text = TextLayer("Summer 2026", outlineWidth = .05f)), 1.0)
        container.store.save(p); project = p
    }

    @Test fun tour() {
        ActivityScenario.launch(MainActivity::class.java)   // launched after the project exists (avoids a stale Home list)
        rule.waitUntil(8000) { rule.onAllNodesWithText("Summer Trip").fetchSemanticsNodes().isNotEmpty() }; Thread.sleep(800)
        shot("01_home")
        rule.onAllNodesWithText("Summer Trip")[0].performClick()
        try { rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("Timeline").fetchSemanticsNodes().isNotEmpty() } } catch (e: Throwable) { shot("zz_fail"); throw e }
        Thread.sleep(2500); shot("02_editor")
        val D = maxOf(project.durationUs, 10 * S) / 1e6
        val videoY = 26 + 34 + 3 + 27.0; val audioY = 26 + 34 + 3 + 54 + 3 + 21.0; val textY = 26 + 17.0
        tap(1.5 / D, videoY); shot("03_clip_selected")
        tool("Effects"); shot("04_effects"); done()
        tool("Transform"); shot("05_transform"); done()
        tool("Speed"); shot("06_speed"); done()
        tap(8.0 / D, videoY); tool("Transition"); shot("07_transition"); done()
        tap(2.0 / D, textY); tool("Text"); Thread.sleep(600); shot("08_text"); done()
        tap(4.0 / D, audioY); tool("Audio"); shot("09_audio"); done()
        tool("Ratio 16:9"); shot("10_aspect"); done()
        tool("Tracks"); shot("11_tracks"); done()
        tool("Media"); shot("12_media"); done()
        rule.onNodeWithContentDescription("Add").performClick(); rule.waitForIdle(); shot("13_add_sheet")
        inst.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); rule.waitForIdle()
        tap(3.0 / D, 8.0); Thread.sleep(1200); shot("14_playhead_mid_transition")
        rule.onAllNodesWithContentDescription("Full screen preview")[0].performClick(); Thread.sleep(1200); shot("15_fullscreen")
        inst.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); rule.waitForIdle()
        rule.onNodeWithText("Export").performClick(); rule.waitUntil(8000) { rule.onAllNodesWithText("Export MP4").fetchSemanticsNodes().isNotEmpty() }; shot("16_export_screen")
        inst.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); rule.waitForIdle()
        inst.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); rule.waitForIdle(); Thread.sleep(800)
        rule.onNodeWithText("Projects").performClick(); Thread.sleep(1200); shot("17_projects")
        rule.onNodeWithText("Assets").performClick(); Thread.sleep(1200); shot("18_assets")
        rule.onNodeWithText("Settings").performClick(); Thread.sleep(1200); shot("19_settings")
        rule.onNodeWithText("Help & tutorials").performScrollTo().performClick(); Thread.sleep(800); shot("20_help")
        inst.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); rule.waitForIdle()
        rule.onNodeWithText("Home").performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("New project")[0].performClick(); Thread.sleep(800); shot("21_create")
    }
}
