package app.clipforge.core

import app.clipforge.core.model.*
import app.clipforge.core.storage.*
import app.clipforge.core.timeline.TimelineOps
import java.io.File
import kotlin.test.*

class StorageTests {
    private lateinit var root: File
    @BeforeTest fun setUp() { root = kotlin.io.path.createTempDirectory("cfstore").toFile() }
    @AfterTest fun tearDown() { root.deleteRecursively() }

    private fun sample(store: ProjectStore): Project {
        var p = store.create("Trip", AspectRatio.R9_16)
        val a = MediaAsset("a1", MediaKind.VIDEO, "content://media/1", "x.mp4", 10_000_000, 1920, 1080, 90, 29.97f, true, "video/avc", "audio/mp4a-latm")
        p = p.copy(assets = listOf(a))
        val vt = p.tracks.first { it.kind == TrackKind.VIDEO }.id
        p = TimelineOps.addClip(p, vt, Clip("c1", ClipType.VIDEO, "a1", 0, 1_000_000, 9_000_000, speed = 1.5, adjust = ColorAdjust(brightness = .2f, sepia = .5f, preset = "Warm"),
            transform = Transform(cropLeft = .1f, rotationDeg = 90f, flipH = true, fit = FitMode.FILL)))
        p = TimelineOps.addClip(p, vt, Clip("c2", ClipType.VIDEO, "a1", 0, 0, 4_000_000))
        p = TimelineOps.setTransition(p, "c2", Transition(TransitionType.DISSOLVE, 500_000))
        val tt = p.tracks.first { it.kind == TrackKind.TEXT }.id
        p = TimelineOps.addClip(p, tt, Clip("t1", ClipType.TEXT, null, 0, 0, 3_000_000, text = TextLayer("Héllo \"quoted\" ✓", outlineWidth = .1f, animIn = TextAnim.TYPEWRITER)), 500_000)
        return p.copy(export = ExportSettings(1440, 60, VideoCodec.H265, 20000))
    }

    @Test fun serializationRoundTripIsLossless() {
        val p = sample(ProjectStore(root))
        assertEquals(p, ProjectCodec.decode(ProjectCodec.encode(p)))
    }
    @Test fun saveThenLoadRestoresProject() {
        val s = ProjectStore(root); val p = sample(s); s.save(p)
        val r = s.load(p.id) as ProjectStore.LoadResult.Ok
        assertEquals(p, r.project); assertFalse(r.recoveredFromBackup)
    }
    @Test fun unknownFieldsAreIgnoredForForwardCompat() {
        val p = sample(ProjectStore(root))
        val js = ProjectCodec.encode(p).replaceFirst("\"name\"", "\"futureField\": 42,\n  \"name\"")
        assertEquals(p, ProjectCodec.decode(js))
    }
    @Test fun newerSchemaIsRejectedClearly() {
        val js = ProjectCodec.encode(sample(ProjectStore(root))).replace("\"schemaVersion\": 1", "\"schemaVersion\": 99")
        assertTrue(assertFailsWith<IllegalArgumentException> { ProjectCodec.decode(js) }.message!!.contains("newer"))
    }
    @Test fun corruptManifestRecoversFromBackup() {
        val s = ProjectStore(root); var p = sample(s)
        s.save(p); p = p.copy(name = "Edited"); s.save(p)
        File(s.dir(p.id), "project.json").writeText("{ not json")
        val r = s.load(p.id) as ProjectStore.LoadResult.Ok
        assertTrue(r.recoveredFromBackup); assertEquals("Trip", r.project.name)  // backup = previous good save
        assertTrue(File(s.dir(p.id), "project.json.corrupt").exists())
    }
    @Test fun corruptWithoutBackupIsReportedNotCrashing() {
        val s = ProjectStore(root); val id = "pbroken"
        s.dir(id).mkdirs(); File(s.dir(id), "project.json").writeText("garbage")
        assertTrue(s.load(id) is ProjectStore.LoadResult.Corrupt)
        assertTrue(s.list().single().corrupted)
    }
    @Test fun badSaveDoesNotReplaceGoodBackup() {
        val s = ProjectStore(root); val p = sample(s); s.save(p)
        File(s.dir(p.id), "project.json").writeText("junk"); s.save(p.copy(name = "N2"))
        File(s.dir(p.id), "project.json").writeText("junk2")
        assertTrue(s.load(p.id) is ProjectStore.LoadResult.Ok)
    }
    @Test fun missingProject() = assertTrue(ProjectStore(root).load("nope") is ProjectStore.LoadResult.Missing)
    @Test fun listRenameDuplicateDelete() {
        val s = ProjectStore(root); val a = s.create("A"); Thread.sleep(5); val b = s.create("B")
        assertEquals(listOf(b.id, a.id), s.list().map { it.id })
        assertTrue(s.rename(a.id, "Alpha")); assertEquals("Alpha", (s.load(a.id) as ProjectStore.LoadResult.Ok).project.name)
        val d = s.duplicate(a.id)!!; assertEquals("Alpha copy", d.name); assertNotEquals(a.id, d.id)
        assertEquals(3, s.list().size)
        assertTrue(s.delete(a.id)); assertEquals(2, s.list().size)
    }
    @Test fun idsCannotEscapeRoot() { assertFailsWith<IllegalArgumentException> { ProjectStore(root).dir("../x") } }
    @Test fun noMediaBytesEmbeddedInJson() {
        val js = ProjectCodec.encode(sample(ProjectStore(root))); assertTrue(js.length < 20_000)
    }
}
