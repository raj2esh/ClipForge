package app.clipforge

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.clipforge.app.ClipForgeApp
import app.clipforge.core.model.*
import app.clipforge.core.storage.ProjectStore
import org.junit.*
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The end-to-end workflow from the product brief, driven through the real UI on a device:
 * create project → import two clips (system picker stubbed with Espresso-Intents) → arrange → trim → split → transition →
 * text → music → preview playback → export → play the exported MP4 → reopen the saved project.
 * Each step asserts on BOTH what the UI shows and what was persisted/produced.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EndToEndUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val container get() = (inst.targetContext.applicationContext as ClipForgeApp).container
    private val density get() = inst.targetContext.resources.displayMetrics.density
    private val shotDir = File(inst.targetContext.filesDir, "shots").also { it.mkdirs() }

    @Before fun setUp() { Intents.init(); container.store.list().forEach { container.store.delete(it.id) } }
    @After fun tearDown() { Intents.release() }

    private fun shot(name: String) {
        rule.waitForIdle()
        val bmp = inst.uiAutomation.takeScreenshot() ?: return
        File(shotDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun pick(vararg names: String) {
        val uris = names.map { Uri.fromFile(TestKit.assetFile(it)) }
        val data = Intent().apply { clipData = ClipData.newRawUri("", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }; if (uris.size == 1) setData(uris[0]) }
        Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, data))
    }
    private fun project(): Project = (container.store.list().first().let { container.store.load(it.id) } as ProjectStore.LoadResult.Ok).project
    private fun waitFor(timeoutMs: Long = 20_000, cond: () -> Boolean) { rule.waitUntil(timeoutMs) { cond() } }
    private fun click(desc: String) { val n = rule.onNodeWithContentDescription(desc); runCatching { n.performScrollTo() }; n.performClick() }
    private fun timelineTap(fx: Double, rowCenterDp: Double) = rule.onNodeWithContentDescription("Timeline").performTouchInput { click(androidx.compose.ui.geometry.Offset((width * fx).toFloat(), (rowCenterDp * density).toFloat())) }
    private val videoRowDp = 26 + 34 + 3 + 27.0     // ruler + overlay row + gap + half a video row

    @Test fun fullWorkflow() {
        // ---- 1. create project
        rule.onAllNodesWithText("New project")[0].performClick()
        rule.onNode(hasSetTextAction()).performTextInput("E2E Test")
        shot("01_create_project")
        rule.onNodeWithText("Create project").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("Timeline").fetchSemanticsNodes().isNotEmpty() }
        waitFor { container.store.list().size == 1 }
        Assert.assertEquals("E2E Test", project().name)
        shot("02_empty_editor")

        // ---- 2. import two clips
        pick("clip_a_720p.mp4", "clip_b_720p.mp4")
        click("Add"); rule.onNodeWithText("Video or photo").performClick()
        waitFor { project().tracks.first { it.kind == TrackKind.VIDEO }.clips.size == 2 }
        val clips0 = project().tracks.first { it.kind == TrackKind.VIDEO }.sortedClips
        Assert.assertEquals(listOf("clip_a_720p.mp4", "clip_b_720p.mp4"), clips0.map { project().asset(it.assetId)!!.displayName })
        Assert.assertEquals(0L, clips0[0].startUs); Assert.assertEquals(clips0[0].endUs, clips0[1].startUs)       // arranged back to back
        Assert.assertEquals(6.0, clips0[0].durationUs / 1e6, 0.1); Assert.assertEquals(5.0, clips0[1].durationUs / 1e6, 0.1)
        Assert.assertEquals(1280, project().assets[0].width)
        rule.waitForIdle(); Thread.sleep(1500); shot("03_two_clips_on_timeline")

        // ---- 3. trim: drag B's right handle left by ~2 s (11 s total fills the timeline width)
        timelineTap(8.5 / 11, videoRowDp)                                                            // select B
        rule.onNodeWithContentDescription("Timeline").performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width - 3f, videoRowDp.toFloat() * density), androidx.compose.ui.geometry.Offset(width * 9f / 11f, videoRowDp.toFloat() * density), 600) }
        waitFor { val b = project().tracks.first { it.kind == TrackKind.VIDEO }.sortedClips.last(); b.durationUs < 4_000_000 }
        val b = project().tracks.first { it.kind == TrackKind.VIDEO }.sortedClips.last()
        Assert.assertEquals("B trimmed to ~3 s", 3.0, b.durationUs / 1e6, 0.6); Assert.assertTrue("trim moved the source out-point", b.sourceOutUs < 5_000_000)
        shot("04_trimmed")

        // ---- 4. split A at 3 s: tap the ruler there, select A, Split
        rule.onNodeWithContentDescription("Timeline").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 3f / 11f, 8f * density)) }
        timelineTap(1.5 / 11, videoRowDp); click("Split")
        waitFor { project().tracks.first { it.kind == TrackKind.VIDEO }.clips.size == 3 }
        val v = project().tracks.first { it.kind == TrackKind.VIDEO }.sortedClips
        Assert.assertEquals(3.0, v[0].durationUs / 1e6, 0.4); Assert.assertEquals(v[0].sourceOutUs, v[1].sourceInUs)
        shot("05_split")

        // ---- 5. transition (crossfade) into the last clip
        timelineTap((v[2].startUs / 1e6 + 1.0) / 11, videoRowDp)
        click("Transition"); rule.onNodeWithText("Crossfade").performClick()
        waitFor { project().tracks.first { it.kind == TrackKind.VIDEO }.sortedClips.last().transitionIn?.type == TransitionType.DISSOLVE }
        val last = project().tracks.first { it.kind == TrackKind.VIDEO }.sortedClips.last()
        Assert.assertTrue("overlap shortened the timeline", last.startUs < v[2].startUs)
        shot("06_transition_panel"); click("Done")

        // ---- 6. text overlay
        click("Text"); rule.waitUntil(5_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("Hello ClipForge")
        waitFor { project().tracks.first { it.kind == TrackKind.TEXT }.clips.firstOrNull()?.text?.text == "Hello ClipForge" }
        shot("07_text_panel"); click("Done")

        // ---- 7. background music
        pick("music_15s.m4a")
        click("Add"); rule.onNodeWithText("Music or audio").performClick()
        waitFor { project().tracks.first { it.kind == TrackKind.AUDIO }.clips.size == 1 }
        Assert.assertEquals("music_15s.m4a", project().asset(project().tracks.first { it.kind == TrackKind.AUDIO }.clips[0].assetId)!!.displayName)
        rule.waitForIdle(); Thread.sleep(1200); shot("08_music_added")

        // ---- 8. preview playback (real CompositionPlayer): the playhead must advance while playing
        timelineTap(0.02, 12.0)                                                                       // ruler: back to the start
        Thread.sleep(1500)                                                                            // let the debounced preview composition build
        val before = playheadText()
        rule.onAllNodesWithContentDescription("Play").fetchSemanticsNodes().forEach { android.util.Log.i("CFPLAY", "Play node bounds=${it.boundsInRoot} id=${it.id}") }
        click("Play"); Thread.sleep(3000)
        shot("08b_after_play_click")
        val during = playheadText()
        rule.onAllNodesWithContentDescription("Pause").fetchSemanticsNodes().let { if (it.isNotEmpty()) click("Pause") }
        Assert.assertTrue("playhead advanced while playing: $before → $during", during > before + 1.0)
        rule.onAllNodesWithText("Preview error", substring = true).assertCountEquals(0)
        shot("09_preview_playing")

        // ---- 9. export
        rule.onNodeWithText("Export").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Export MP4").fetchSemanticsNodes().isNotEmpty() }
        shot("10_export_settings")
        rule.onNodeWithText("720p").performClick()
        rule.onNodeWithText("Export MP4").performClick()
        rule.waitUntil(180_000) { rule.onAllNodesWithText("Export complete", substring = true).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText("Export failed", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("11_export_done")
        rule.onAllNodesWithText("Export failed", substring = true).assertCountEquals(0)

        // ---- 10. play the exported MP4 (MediaStore URI) with the platform decoder AND ExoPlayer
        val (uri, meta) = latestExport()
        Assert.assertEquals("export duration ≈ timeline", project().durationUs / 1000.0, meta.durationMs.toDouble(), 700.0)
        Assert.assertEquals(1280, meta.width); Assert.assertEquals(720, meta.height); Assert.assertTrue(meta.hasAudio)
        playToEnd(uri)
        Intents.intending(hasAction(Intent.ACTION_VIEW)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, null))
        rule.onNodeWithText("Play").performClick(); Intents.intended(hasAction(Intent.ACTION_VIEW))     // "Play" hands the MP4 to a viewer
        rule.onNodeWithText("Done").performClick()

        // ---- 11. reopen the saved project
        val persisted = project()
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Timeline").fetchSemanticsNodes().isNotEmpty() }
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }       // editor → home
        rule.waitUntil(10_000) { rule.onAllNodesWithText("RECENT PROJECTS").fetchSemanticsNodes().isNotEmpty() }
        shot("12_home_with_project")
        rule.onAllNodesWithText("E2E Test")[0].performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("Timeline").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1500); shot("13_reopened")
        val reloaded = (ProjectStore(File(inst.targetContext.filesDir, "projects")).load(persisted.id) as ProjectStore.LoadResult.Ok).project
        Assert.assertEquals(persisted.tracks, reloaded.tracks)
        Assert.assertEquals("clips survived: 3 video, 1 text, 1 audio", listOf(3, 1, 1), listOf(TrackKind.VIDEO, TrackKind.TEXT, TrackKind.AUDIO).map { k -> reloaded.tracks.first { it.kind == k }.clips.size })
        rule.onNodeWithContentDescription("Split").assertExists()
    }

    private fun playheadText(): Double {
        val t = rule.onAllNodes(hasText("/", substring = true))[0].fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text][0].text
        val head = t.substringBefore("/").trim(); val parts = head.split(":", "."); return parts[0].toDouble() * 60 + parts[1].toDouble() + (parts.getOrNull(2)?.toDouble() ?: 0.0) / 100
    }
    private class Meta(val durationMs: Long, val width: Int, val height: Int, val hasAudio: Boolean)
    private fun latestExport(): Pair<Uri, Meta> {
        val c = inst.targetContext.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.RELATIVE_PATH),
            "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("E2E_Test%"), "${MediaStore.Video.Media.DATE_ADDED} DESC")!!
        c.use { Assert.assertTrue("export row in MediaStore", it.moveToFirst()); Assert.assertTrue(it.getString(2).startsWith("Movies/ClipForge")) }
        val id = c.let { cc -> inst.targetContext.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("E2E_Test%"), "${MediaStore.Video.Media.DATE_ADDED} DESC")!!.use { x -> x.moveToFirst(); x.getLong(0) } }
        val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
        val r = MediaMetadataRetriever(); r.setDataSource(inst.targetContext, uri)
        return uri to Meta(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt(), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes").also { r.release() }
    }
    private fun playToEnd(uri: Uri) {
        val ended = CountDownLatch(1); var error: Throwable? = null; lateinit var p: ExoPlayer
        inst.runOnMainSync {
            p = ExoPlayer.Builder(inst.targetContext).build()
            p.addListener(object : Player.Listener { override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) ended.countDown() }; override fun onPlayerError(e: androidx.media3.common.PlaybackException) { error = e; ended.countDown() } })
            p.setMediaItem(MediaItem.fromUri(uri)); p.prepare(); p.play()
        }
        Assert.assertTrue("exported MP4 plays to the end", ended.await(60, TimeUnit.SECONDS)); inst.runOnMainSync { p.release() }
        Assert.assertNull("no playback error: $error", error)
    }
}
