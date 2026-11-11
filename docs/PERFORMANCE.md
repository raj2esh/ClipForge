# Performance & memory

| Concern | Measure |
|---|---|
| Preview smoothness | Preview renders a **proxy canvas** (360/540/720p, default 540p) through the same Composition; user-selectable in Settings |
| Preview rebuild cost | `PreviewController.update` skips rebuilds when render-relevant data is unchanged; ViewModel debounces edits by 350 ms so drags/sliders don't thrash the player |
| Thumbnails | decoded at 96 px height with `getScaledFrameAtTime` (never full-res), 500 ms bucket keys, `LruCache` capped at min(heap/12, 48 MB), 2 decode threads, ≤ 4 cached `MediaMetadataRetriever`s, cancellation when a strip scrolls away (`collectLatest`) |
| Waveforms | streaming decode, 1 byte per 20 ms (1 h ≈ 180 KB), persisted in `cacheDir/waveforms` |
| Export memory | Transformer streams frame-by-frame; no list of frames is ever held. Audio is processed in the buffers Media3 hands over (`GainFadeAudioProcessor` is O(1)) |
| Decoder limits | max 4 video lanes; a track with transitions uses 2; warnings shown beyond that |
| Memory pressure | `onTrimMemory` ≥ RUNNING_LOW evicts the thumbnail cache; Settings has *Clear cache* |
| Main thread | file IO, probing, import copy, waveform decode, thumbnails, autosave all run off-main; GL work runs on Media3's GL thread |
| Lifecycle | preview paused and project flushed on `ON_STOP`; `PreviewController.release()` on ViewModel clear; `PlayerView` detaches its player on release |
| Timeline recomposition | one `Canvas`; per-frame state (`playheadUs`, `viewport`) read only in the draw phase; thumbnails/waveforms loaded in a `LaunchedEffect` keyed by quantised viewport |
| Autosave | JSON manifest (a few KB, no media) written atomically 800 ms after the last edit |

Measured numbers (export speed, preview behaviour on the test phone) are in `docs/TESTING.md`; nothing here claims real-time 4K/60 performance.
