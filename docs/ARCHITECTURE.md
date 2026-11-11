# ClipForge architecture

Offline Android video editor. Kotlin · Jetpack Compose · Media3 (Transformer/CompositionPlayer/effects) · kotlinx.serialization · DataStore (preferences only). No backend, no database, no `INTERNET` permission.

```
app.clipforge
├─ core/                    pure Kotlin where possible (JVM-unit-testable)
│  ├─ model/                Project, Track, Clip, Transform, ColorAdjust, Transition, TextLayer, ExportSettings (all times = µs)
│  ├─ timeline/             TimelineOps (immutable edit ops), EditHistory (undo/redo), Viewport (time↔px), Geometry (OutputSize, ExportValidator)
│  ├─ storage/              ProjectStore + ProjectCodec (JSON manifests, atomic writes, backup recovery)
│  ├─ design/               Dark Pro theme, self-drawn icon set, shared components
│  └─ common/               ids, time formatting
├─ render/                  THE single source of truth for preview and export
│  ├─ RenderPlan            Project → lanes / gaps / transition spans / overlays / audio lanes (pure, unit-tested)
│  ├─ CompositionFactory    RenderPlan → Media3 Composition
│  ├─ ColorGradeEffect      one GLSL shader: colour, blur, sharpen, vignette, fades, wipe mask
│  ├─ Compositor            VideoCompositorSettings: per-lane position/scale/opacity + transition motion
│  ├─ TextOverlays          text/sticker bitmap overlays + animations
│  └─ GainFadeAudioProcessor streaming volume + fades
├─ media/                   MediaProbe, ImportManager (SAF), ThumbnailCache (LRU, cancellable), WaveformExtractor (streaming peaks)
├─ audio/                   VoiceRecorder (AudioRecord → WAV), AudioExtractor (lossless audio copy)
├─ playback/                PreviewController (Media3 CompositionPlayer)
├─ export/                  ExportEngine (Transformer), ExportManager (+foreground service), DeviceCaps (MediaCodecList)
├─ feature/                 home · projects · editor (+timeline, panels) · export · assets · settings · help
├─ monetization/            AdGateway boundary (NoAds)
└─ app/                     Application, Container (hand-wired DI), SettingsRepository
```

## Layering rules
* `core.*` never imports Android UI or Media3 (the model/timeline/storage are plain JVM, 96 unit tests run without a device).
* `render.*` is the only place that knows about Media3 effects. UI and ViewModels talk to it through `PreviewController` and `ExportEngine`.
* UI observes `StateFlow`s from `EditorViewModel`; all edits flow through `commit()` which records an undoable command, schedules autosave and (debounced) refreshes the preview.

## One composition, two consumers
`Project → RenderPlanner.plan → CompositionFactory.build → Composition` is used by **both** `CompositionPlayer` (preview) and `Transformer` (export). Effects, transitions, speed, text, volume/fades and layer order therefore cannot diverge. Known differences are listed in `docs/MEDIA_ENGINE.md`.

## Concurrency
Kotlin coroutines. `EditorViewModel` on `viewModelScope`; IO on `Dispatchers.IO`; thumbnail decoding on a 2-thread limited dispatcher; export on the app scope (survives navigation) while a foreground service keeps the process alive. Media3 objects live on the main looper.

## Persistence
`filesDir/projects/<id>/project.json` (+ `.bak`, `.corrupt`) and `media/` for private copies/recordings. Autosave 800 ms after the last edit, on stop and on ViewModel clear. See `docs/TIMELINE_ENGINE.md`.

## Design
`design/DESIGN_COMPARISON.md` documents the three HTML prototypes and the choice of **Dark Pro**.
