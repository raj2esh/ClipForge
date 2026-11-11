# ClipForge

A complete **offline video editing studio for Android** — multi-track timeline, trim/split/move, transitions, speed, colour effects, text & sticker overlays, music + voice-over, live preview and real MP4 export. No account, no ads, no network permission.

* Package `app.clipforge` · Kotlin · Jetpack Compose · Media3 (Transformer / CompositionPlayer / GL effects) · minSdk 26 / targetSdk 36
* Design: **Dark Pro** (chosen from three prototypes in `design/prototypes/`, report in `design/DESIGN_COMPARISON.md`)

## Build & run
```
./gw.sh :app:assembleDebug          # builds on the build host (see env.sh); toolchain: JDK 21, Gradle 9.8, Android SDK 36/37
# APK: app/build/outputs/apk/debug/app-debug.apk
./gw.sh :app:testDebugUnitTest      # 96 JVM tests
./dev.sh build && ./dev.sh install  # debug + androidTest APKs onto the attached phone
./runtests.sh ExportFidelityTest    # on-device export tests, one process per test
./e2e.sh                            # end-to-end UI workflow test
./tour.sh                           # walks every screen and saves screenshots to build-output/tour/
```
Release: `./gw.sh :app:assembleRelease` (R8 + resource shrinking). It is **unsigned** unless a git-ignored `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) exists — no signing keys are part of this repo.

## Documentation
| Doc | Content |
|---|---|
| `docs/ARCHITECTURE.md` | modules, layering, one-composition-two-consumers |
| `docs/MEDIA_ENGINE.md` | what Media3/MediaCodec/OpenGL do, preview-vs-export differences, codec & device limitations |
| `docs/TIMELINE_ENGINE.md` | model, time↔pixel maths, edit operations, transitions, undo/redo |
| `docs/EXPORT_PIPELINE.md` | validation → encode → output verification → MediaStore |
| `docs/PERFORMANCE.md` | memory/threading measures |
| `docs/TESTING.md` | **what was actually run and its results**, device matrix, what is NOT verified |
| `docs/PRIVACY.md` | permissions and data handling |
| `docs/ROADMAP.md` | remaining work |

## Supported media
Video: MP4/M4V, MOV, MKV, WebM, 3GP — *whatever the phone's decoders handle* (flagged at import). Images: JPEG, PNG, WebP. Audio: MP3, AAC/M4A, WAV, OGG, FLAC. Export: MP4, H.264 (baseline) or H.265 (if the device has an encoder) + AAC.

## Permissions
`RECORD_AUDIO` (voice-over, requested on first use), `FOREGROUND_SERVICE` (+`MEDIA_PROCESSING`/`DATA_SYNC`) and `POST_NOTIFICATIONS` (export progress). No storage, network, camera or location permissions.

## Known limitations (short list — details in the docs)
4K export is rejected by the test phone's encoder (limit is reported per device in Settings); max 4 simultaneous video layers; no keyframes; still-photo EXIF rotation isn't applied; only one physical device/Android version (15) was available for testing.
