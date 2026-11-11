# Testing — what was actually run

Device: **vivo V2312 (MediaTek, Android 15, 1080×2408)** — the only device available. Build host: JDK 21, Gradle 9.8, AGP 9.5, Kotlin 2.4. Media3 1.11.1.
Test media (generated with ffmpeg, in `testdata/` and `app/src/androidTest/assets/`): 720p H.264/AAC clip with colour bars (6 s), 720p SMPTE-bars clip (5 s), silent 540×960 portrait clip, PNG image, 15 s M4A tone.

## Summary
| Suite | Where | Result |
|---|---|---|
| Unit tests (JVM) | `app/src/test` | **96 / 96 pass** |
| Lint (`lintDebug`) | build host | **0 errors**, 22 warnings (Media3 `UnsafeOptInUsageError` disabled deliberately) |
| Media/storage integration | device, `MediaIntegrationTest` | **12 / 12 pass** |
| Export fidelity | device, `ExportFidelityTest` (one process per test) | **34 / 34 pass** |
| Export via service (separate process) | device, `ExportServiceTest` | **3 / 3 pass** (incl. **10 consecutive exports**, cancel + re-export) |
| End-to-end UI workflow | device, `EndToEndUiTest` (Compose) | **1 / 1 pass** |
| Visual tour (21 screens/panels) | device, `VisualTourTest` | passed; screenshots in `docs/screenshots/` |
| Export capability matrix | device, `ExportMatrixTest` | recorded below |

## Unit tests (96)
Timeline coordinate conversion & zoom anchoring (1000 zoom cycles, < 1 ms drift) · clip duration/speed maths · trim · split · reorder · duplicate · ripple delete · locked tracks · transition timing & blockers · **3000-step randomised edit fuzz** (no overlap / negative times; found 3 real bugs) · undo/redo incl. gesture coalescing and bounds · aspect-ratio output sizes · export validation (resolution/fps/codec/bitrate/output) · project JSON round-trip, forward-compat, newer-schema rejection, corrupt-manifest recovery from backup, atomic save · render planning (lanes, gaps, audio crossfade, missing media, lane limit) · transition maths · fade-gain curve · overlay animation · waveform indexing.

## End-to-end UI test (the workflow from the brief)
Driven through the real UI; the system file picker is stubbed with Espresso-Intents (returns real files). Steps asserted against both UI and persisted/produced data:
1. create project (name + 16:9) ✔ 2. import **two video clips** ✔ (metadata 1280×720, back-to-back on the timeline) 3. **trim** by dragging the clip's end handle ✔ 4. **split** at the playhead ✔ (source continuity) 5. **crossfade transition** ✔ (clips overlap, timeline shortens) 6. **text overlay** edited through the text panel ✔ 7. **background music** ✔ 8. **preview playback** with the real CompositionPlayer ✔ (playhead advances) 9. **export** MP4 through the service ✔ 10. **play the exported MP4**: MediaStore row in `Movies/ClipForge`, duration within 0.7 s of the timeline, 1280×720, audio present, **ExoPlayer plays it to the end with no error**, "Play" fires `ACTION_VIEW` ✔ 11. **reopen the saved project** from Home; tracks equal what was saved (3 video clips, 1 text, 1 audio) ✔.

## Export fidelity (real exports inspected with platform decoders)
Clip order · trim/split durations · crossfade blend colours · wipe (left half = incoming, right = outgoing) · slide push · zoom renders · fade from/to black · speed 2× / 0.5× durations · grayscale & sepia pixels · brightness · **text burned in and absent after its end** · gaps are black · image clips · all five aspect ratios' frame sizes · fit letterboxes / fill crops · flip · position & scale · crop · two video tracks (top layer on top) · **audio**: music audible, 0.5 volume ≈ half RMS, mix louder than either source, fade-out reduces the tail, start offset honoured, muted → silent · H.264+AAC tracks present · bitrate setting changes file size · 24 fps frame count · H.265 · empty project rejected · missing source fails cleanly with no temp file · cancellation cleans temp files · MediaStore output (path, MIME, size, not pending, readable).

## Real export capability of the test phone (measured, 2 s clip)
| Config | Result |
|---|---|
| 720p30, 1080p30 / 24 / 60, 1440p30 H.264 | **work** (1080p60 ≈ 0.7× real time, others ≈ 1×) |
| 1080p30 H.265 | **works** |
| 9:16 1080×1920, 1:1 1080×1080 | **work** |
| **2160p (4K) H.264 and H.265** | **rejected by the encoder** (`ENCODING_FORMAT_UNSUPPORTED`; device reports max 2560×1440). The UI marks 4K ✕ and offers a compatible alternative. **4K export was NOT verified to work on any device.** |

## Findings that changed the product
* Media3's compositor draws input 0 on top and is driven by it → background lane + reversed lane order.
* Effects get sequence time (wipe/fades corrected). CompositionPlayer needs source durations, `MultipleInputVideoGraph`, and a fresh player per composition (re-setting hung in BUFFERING).
* `decodeStream` returns null in bounds-only mode → every image import would have failed (caught by the integration test).
* Lint found two API-29 calls with minSdk 26 (fixed).
* **Codec wedge**: on this MediaTek phone the 3rd–4th consecutive export *inside one process* froze every thread. Exports therefore run in a dedicated `:export` service process that exits after each job (10 consecutive exports pass), with a 60 s stall watchdog in the UI process.
* Fullscreen preview needed a fresh player (surface cannot be re-bound).

## NOT verified (be sceptical of anything here)
* Any device other than the vivo V2312 / Android 15 (other Android versions, screen sizes, tablets, Qualcomm/Exynos encoders). Android 8–13 behaviour is untested.
* 4K, 60 fps beyond a 2 s 1080p clip, long (>1 min) or large-file exports, thermal behaviour, battery.
* Export with notifications/foreground-service permission denied; behaviour when the UI process is killed mid-export (designed for, not tested).
* HEVC/MKV/MOV *import* variants beyond the generated H.264 samples; EXIF-rotated photos; 10-bit/HDR sources.
* Preview smoothness under load (stutter was not measured), memory-pressure behaviour (`onTrimMemory` path), 2+ simultaneous 1080p video layers in real time.
* Release (R8) build: only launch + project creation were smoke-tested with a throw-away key; export in the release build was not run. The release APK is unsigned.
* Missing-media relinking was tested at the manager level (`relinkingReplacesTheMissingFile`), not through the UI; voice-over was tested at the recorder level, not through the UI mic button.
* Accessibility (TalkBack), RTL, dark/light variants (dark only), large font scales.
* The photo picker / `OpenDocument` real system UI (stubbed in the e2e test; `takePersistableUriPermission` path not exercised with a real provider).
