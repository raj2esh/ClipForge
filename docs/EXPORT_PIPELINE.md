# Export pipeline

`ExportScreen → ExportManager.start → ExportEngine.export`

1. **Validate** (`ExportValidator` + `DeviceCaps`): resolution, fps, codec and bitrate against the device's reported encoder limits. Unsupported combinations are explained and a compatible alternative is one tap away (never silently changed — `setEnableFallback(false)`).
2. **Plan**: `RenderPlanner.plan(project, OutputSize.of(aspect, shortSide))`.
3. **Compose**: `CompositionFactory.build(..., Mode.EXPORT)` (adds the frame-rate limiter).
4. **Encode**: Media3 `Transformer`, H.264 (`video/avc`) or H.265 (`video/hevc`) + AAC, MP4 muxer, user bitrate; hardware encoder where available (`DefaultEncoderFactory`). Frames stream decoder → GL → encoder; memory is bounded.
5. **Progress / cancel**: polled every 200 ms; cancelling the coroutine cancels the Transformer and deletes the partial file.
6. **Validate output**: re-open the produced file with `MediaMetadataRetriever` and check size > 0, a video track, an audio track when audio was expected, and duration within max(300 ms, 5 %) of the timeline (`ExportValidator.validateOutput`). A failing check is reported as a failure, not as success.
7. **Publish**: copy to `Movies/ClipForge` via `MediaStore` (pending → visible; no storage permission). Temp files in `cacheDir/exports` are removed on completion, cancel, failure and app start.
8. **Share / play**: Sharesheet (`ACTION_SEND` with the MediaStore URI) and `ACTION_VIEW`.

Background export: `ExportService` (foreground service, type `mediaProcessing` on Android 15+, `dataSync` before) shows a progress notification with a Cancel action. The export keeps running if the user leaves the app; if the notification permission is denied the export still runs (visible app) – this is a degraded mode we cannot fully verify on every OEM.

Resolutions: 720p / 1080p / 1440p / 2160p by *short side* (9:16 1080p = 1080×1920). fps 24/30/60. Bitrate 1–60 Mbps, "recommended" button per resolution/fps/codec.

Error mapping (`ExportEngine.describe`): encoder init/format unsupported → "try lower resolution, 30 fps or H.264"; decoder problems → "a clip uses a format this device can't decode"; missing/forbidden file → "open Assets to relink".
