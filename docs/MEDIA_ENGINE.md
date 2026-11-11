# Media engine

## What does what
| Responsibility | Component | Why |
|---|---|---|
| Decode / GL effects / encode / mux for **export** | Media3 Transformer (MediaCodec + OpenGL ES under the hood) | Hardware codecs, frame-by-frame streaming (bounded memory), well-tested muxer |
| **Preview** | Media3 `CompositionPlayer` on the same `Composition` | Same shaders/compositor as export |
| Colour/blur/vignette/fades/wipe | custom GLSL (`ColorGradeEffect`) as a Media3 `GlEffect` | one parameter model; runs in preview and export |
| Layer compositing, transition motion, position/scale/opacity | `VideoCompositorSettings` (`PlanCompositor`) | Media3's multi-input compositor |
| Text / sticker | `BitmapOverlay`s drawn with `StaticLayout` at canvas-pixel scale | full typographic control, animations via time-varying `OverlaySettings` |
| Metadata probe | `MediaExtractor` + `MediaMetadataRetriever` + `MediaCodecList` | no extra dependency |
| Thumbnails | `MediaMetadataRetriever.getScaledFrameAtTime` | decodes at thumbnail size |
| Waveforms | `MediaExtractor` + `MediaCodec` streaming decode → peak per 20 ms | O(duration/20 ms) bytes |
| Voice-over | `AudioRecord` → WAV (streamed to disk) | |
| Audio extraction | `MediaExtractor` + `MediaMuxer` (stream copy) | lossless, instant |

We did **not** use `MediaExtractor → MediaCodec → MediaMuxer` by hand for the export: re-implementing frame pacing, A/V sync, and GL plumbing would be a large risk for no capability gain.

## Composition structure (verified on device)
* Input 0 = a 16×16 black still spanning the whole timeline (Media3's compositor is driven by its first input; this also renders gaps black).
* Inputs 1…n = video lanes, **top-most layer first** (the compositor draws earlier inputs *on top*; we measured this).
* A track with transitions uses two lanes (A/B alternation) so outgoing and incoming clips are on screen together.
* Audio: every video-lane clip contributes its own audio; audio tracks are audio-only sequences; Media3 mixes all sequences. Overlap transitions cross-fade the two clips' audio automatically.
* Effects chain per clip: `Crop → ColorGradeEffect → ScaleAndRotate (flip/rotate) → Presentation (fit/fill to canvas)`; position/scale/opacity are compositor settings; text/sticker overlays and the frame-rate limiter are composition-level effects.
* Findings that shaped the design are recorded in code comments (e.g. adding a `Presentation` effect to the background still made every other lane render black; effects receive *sequence* time, so the wipe/fade shaders subtract the clip start).

## Preview vs export differences (honest list)
1. Preview renders a **proxy canvas** (360/540/720 short side, default 540); export uses the chosen size. Text size is relative to canvas height so it scales identically; very fine detail (sharpen, 1-px outlines) looks coarser in preview.
2. Preview does not apply the export **frame-rate limiter** (`FrameDropEffect`).
3. Preview audio goes through the device audio sink; export encodes AAC (small level differences are possible from encoder gain; levels are otherwise identical).
4. If the device cannot decode all layers simultaneously, the preview may stutter while export (which is not real-time) still succeeds.

## Codec / device limitations
* H.264 + AAC in MP4 is the baseline everywhere. H.265 export only if `MediaCodecList` reports an encoder (checked at runtime; UI marks unsupported options ✕ and offers a compatible alternative).
* Maximum export size/fps come from the encoder's reported capabilities (`DeviceCaps`) — **reported limits are not a guarantee of real-time or even successful 4K/60 on every phone**; only configurations that were actually exported are claimed in `docs/TESTING.md`.
* Import: anything the phone's decoders handle (MP4/M4V, MOV where the codecs are supported, MKV/WebM on most devices, 3GP; JPEG/PNG/WebP; MP3/AAC/M4A/WAV/OGG/FLAC). Unsupported codecs are flagged at import.
* Max 4 simultaneous video layers (`RenderPlanner.MAX_VIDEO_LANES`) because mid-range phones typically expose ~4 hardware decoder instances; extra layers are not rendered and a warning is shown.
* Trim points are applied with millisecond precision (Media3 clipping), speed changes use Media3's speed provider (Sonic time-stretch when "keep pitch" is on, plain rate change otherwise).
* Container rotation metadata is honoured by Media3; EXIF rotation of still images is not applied (documented gap).
