---
# still-vj2i
title: 'Pebble: weird animation when cancelling dictation'
status: completed
type: bug
created_at: 2026-11-15T21:55:24Z
updated_at: 2026-11-15T23:30:00Z
---

Pedro (0.7.2): cancelling a dictation on the dictate-anywhere pebble shows a weird animation. Inspect frame by frame and fix.

- [x] List every way a dictation ends on the pebble (X, tick, 2-minute stop, transcription error or nothing heard, service off; drag and long-press only work on the closed pebble; focus leaving doesn't end a dictation)
- [x] Reproduce on an emulator with the debug audio hook and record frame by frame
- [x] Fix the slide after the pill closes (and the slide-in on open)
- [x] Fix the wave on cancel: amplitude pop, hard stop, chase that never settled
- [x] Check confirm → transcribing → done and Remove animations
- [x] What's new (0.7.3), version 13 / 0.7.3, docs

## Summary of Changes

**Glitch.** The pill and the closed pebble share one accessibility-overlay window pinned to the screen edge. Opening and closing change its width, which moves its far (left) edge, and Android plays its window *move animation* on that. After the X, the pebble arrived at the edge and was then pulled ~36 px to the left before sliding back. On the emulator this was frames #72–#75 (5.377–5.533 s) of the before recording: x 436 → 400 → 428 → 434 → 436. Pedro saw this as "the icon slides across the screen". Opening showed the reverse: the pill slid in from beyond the right edge. On top of that, the X dropped the wave's voice swell to nothing in one frame, and the water snapped from full speed toward the nearest whole turn, sometimes backwards.

**Fix.**
- `DictateService`: `params.setCanPlayMoveAnimation(false)` (Android 14+). The open/close and drag animations are already Still's own.
- `Pebble`: the water now has a speed that eases between modes (0.12 s). When the dictation ends, a resting turn is chosen once, ahead in the direction of travel and at least as far as its speed would carry it. A critically damped spring (ω 6 rad/s) then brings it there, so it never overshoots or winds back, and it lands exactly on the resting shape. The voice swell now falls away with the level's slow release instead of vanishing. Closing cancels the buttons' press spring so it can't fight the close.
- Verified on an emulator: after the fix the pebble holds x 436 from the frame after the close; the final frame matches the pre-dictation pebble pixel for pixel (cancel and done). With Remove animations on, the pill opens and closes at once and nothing moves.
- Android 13 still gets the system's move animation; there is no public switch before API 34.
