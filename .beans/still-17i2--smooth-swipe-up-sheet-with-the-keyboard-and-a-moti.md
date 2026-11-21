---
# still-17i2
title: Smooth swipe-up sheet with the keyboard, and a motion-check skill
status: completed
type: bug
priority: normal
created_at: 2026-11-21T11:33:08Z
updated_at: 2026-11-21T11:33:43Z
---

Pedro's screen recording (2026-11-21, 0.9.6): opening the swipe-up sheet is jittery. Coordinator's frame analysis: the sheet rises and decelerates (quarter-res y 562→473 over ~100 ms), then the keyboard inset kicks in and the sheet accelerates again (473→430→374→337) before settling: two motions stitched with a velocity jump. Also build a reusable skill to record and check animations so every future change is verified.

## Checklist

- [x] check-motion skill: `.claude/skills/check-motion/SKILL.md` + `scripts/motion-check.py` (video probe, trace, slow mode, gfxinfo, plots, contact sheets)
- [x] Debug hooks: `Motion.trace` (StillMotion log tag) and `debugSwipe` (a swipe with a real release speed)
- [x] Reproduce the jitter (Pedro's video and the emulator, 5x slow)
- [x] Fix: sheet reserves the keyboard's height and rises once; settle carries the finger's speed; no repeated frame at release
- [x] Closing: Back, dim tap, swipe down (carries the finger's speed), opening an app (checked; follow-up filed)
- [x] Animations off
- [x] Docs: DESIGN.md (Shortcuts, Motion), docs/implementation.md, AGENTS.md line
- [x] What's new entry (0.9.7, wave)
- [x] Validations: backend tests, assembleDebug + lintDebug
- [ ] Pedro's phone with SwiftKey (coordinator)

## Summary of Changes

- **Cause:** the sheet settled at its gesture-bar height with its own 320 ms animation, then the keyboard inset (arriving ~100 ms later) grew its bottom padding frame by frame and lifted it again: two motions with a speed jump.
- **Fix (`ShortcutSheet`):** when it settles and asks for the keyboard, the sheet reserves the keyboard's height at its foot at once (last height seen on this screen, `still` › `keyboard_<h>`, else 37%), compensating its translation so nothing moves that frame, and rises once to its final place while the keyboard slides into the room. `onStart` of the IME animation gives the real height; a difference is absorbed by the rise in flight or one 260 ms glide. No keyboard within 1 s: the room goes. The settle is driven per frame from the release time (`Rise`), starts at the finger's speed (Hermite, 200–460 ms, no overshoot), so there's no repeated first frame or pause at release. Swipe-down close also carries the finger's speed and accelerates out; Back/dim close accelerates from rest as before. Pull-down ignores touches while closing.
- **Tools:** `Motion.trace` (debug + `setprop log.tag.StillMotion DEBUG`), `debugSwipe` intent extra (debug), `scripts/motion-check.py`, `check-motion` skill.
- **Shared code:** additive debug-only hooks in `Motion` and one line in `MainActivity.handle`.
- **Deferred:** still-17h5 (keyboard follows a pull-down), still-qa1o (keyboard over bare home for a frame when opening an app). Not tested: SwiftKey (not installable on the google_apis emulator), real 120 Hz phone timing.
