# Roadmap / remaining work

Not done in this version (honest list):
* **Keyframes** – position/scale/opacity are static per clip; only text animations and transitions move.
* **Per-clip audio EQ / noise reduction**, audio ducking, beat detection.
* **Reverse playback**, freeze frame, speed ramps (the speed provider supports them; no UI yet).
* **Chroma key, masks, blend modes** for overlay tracks.
* **Custom bundled fonts** — currently the Android system families (Roboto/Noto etc.) so no third-party font licences are involved; add OFL fonts with licence files when desired.
* **EXIF rotation** of still photos is not applied.
* **Proxy media** (pre-transcoded low-res files) for 4K/HEVC sources on weak phones; today only the render canvas is proxied.
* **Drag-and-drop between tracks via long-press multi-select**, multi-clip selection.
* **Tablet / landscape layouts** with side panels.
* **Instrumented UI coverage on more devices / Android versions** (only one phone was available).
* **Signed release build, Play Store listing, privacy-policy hosting** (see `RELEASE.md` placeholders in README).
* **Optional AdMob integration** behind `AdGateway` (Home/Projects only) if monetisation is wanted; premium tier hooks.
