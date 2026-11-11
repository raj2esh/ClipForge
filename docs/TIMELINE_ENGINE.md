# Timeline engine

## Model (`core/model/Model.kt`)
`Project → Track[] → Clip[]`. Track kinds: `VIDEO` (video + photo clips), `AUDIO`, `TEXT` (text + sticker overlays). Multiple tracks of each kind are supported; draw order is list order (later = above).
A `Clip` stores: `startUs` (timeline position), `sourceInUs/sourceOutUs` (range in the source media at 1×), `speed`, transform (crop, rotate, flip, scale, position, fit/fill, opacity), colour adjustments, volume/fades, `transitionIn`, `fadeToBlackUs`, optional `TextLayer`.
**All time is Long microseconds.** `durationUs = (out − in) / speed`.

## Time ↔ screen (`Viewport`)
The viewport is `(startUs, usPerPx)` – *time-based*, never pixel-based. Zoom keeps the anchor time fixed (`zoomAround`), clamps to 0.5 ms/px … 200 ms/px, and 1000 zoom in/out cycles drift < 1 ms (unit-tested). `snapTime` snaps to clip edges, playhead and 0 within 10 px.

## Editing (`TimelineOps`, immutable)
| Operation | Rules |
|---|---|
| addClip / moveClip / duplicateClip | `resolvePlacement` finds the nearest free slot (no overlaps on video/audio tracks; text tracks may overlap); locked tracks and wrong-kind tracks are rejected |
| trimStart / trimEnd | source range limited to the asset, min length 100 ms, can't run into a neighbour; images extend freely |
| splitClip | source continuity `left.out == right.in`, total duration preserved to ±1 µs, min 100 ms each side; fades move to the correct half |
| reorder | moves within the track and re-packs gaplessly |
| setSpeed | 0.1×–8× (presets 0.25–2×); later clips ripple; images/text rejected |
| delete | optional ripple |
| tracks | add, hide, lock, remove-if-empty |

`normalize()` runs after every operation: sorts, drops transitions whose geometry no longer matches, and repairs accidental overlaps. A 3000-step randomised test asserts no overlap/negative time ever results (it found and fixed three real bugs).

## Transitions
Overlap types (crossfade, slide left/right, wipe, zoom) require the previous clip on the same track to *touch* this one. Applying one overlaps the clips by `d` (≤ ½ of the shorter clip) and ripples later clips left by `d`, so the timeline shortens by `d`; removing/changing it reverses that exactly. Fade from black / fade to black are single-clip and don't ripple. `transitionBlocker()` returns the human-readable reason a transition is unavailable and the UI shows it instead of silently ignoring the request.

## Undo / redo (`EditHistory`)
Command log: each entry holds label + before/after immutable snapshots (structural sharing keeps this cheap). Continuous gestures (drag, trim, slider) are *coalesced* into one undoable step; bounded to 100 entries; any new edit clears redo.

## Timeline UI (`feature/editor/TimelineView.kt`)
Single Compose `Canvas`: ruler with adaptive tick spacing, track lanes (text/overlay, video top→bottom, audio), clip rendering with thumbnail tiles / waveform / badges, transition hatch, fade ramps, selection handles, snap guide, glowing playhead. One custom pointer handler implements: tap select, ruler scrub, trim-handle drag, drag-to-move (incl. cross-track), pan, pinch zoom + two-finger pan, haptic ticks on snap.
