---
# still-rfrs
title: Animations and small moments of delight
status: completed
type: feature
created_at: 2026-11-15T20:18:19Z
updated_at: 2026-11-15T20:18:19Z
---

Pedro: animate the wave at the bottom, button presses, speaking/listening, and add happy little moments of spark. Use Impeccable's animate and delight playbooks (+ android.md).

## Motion thesis

Everything ends in stillness. The water line is the focal moment: a pebble dropped in still water. Motion explains state (pressed, listening, transcribing, thinking) and settles back to rest; nothing loops forever.

## Checklist

- [x] Water line: full pen draw on the first look of the day; a short tide (slow drift that eases to rest) on each return; a ripple from the pebble end when you come back home from Still's pages; a ripple where you touch it. Paused when home isn't visible.
- [x] Press feedback on every pill and pebble: ink pressed into paper (scale down, shadow lowers, soft spring back); light haptic on pebbles.
- [x] Listening: ink rings spread from the mic pebble with your voice (assistant and report); transcribing breathes; a small settle when the text lands.
- [x] Thinking: status line breathes while the model works.
- [x] Page transitions: shared-axis fade and rise between home, assistant, answer, settings, apps.
- [x] What's new: sheet slides up, entries slide in the direction you step, slides away on close.
- [x] Sparks: confirm haptic when an action opens or a report is sent; reject haptic when the assistant fails; greeting settles in after the day's first line.
- [x] Remove animations respected everywhere (animator scale 0: no motion).
- [x] Recordings reviewed; DESIGN.md + implementation docs updated; What's new 0.6.1; version 10 / 0.6.1.

## Summary of Changes

Motion for 0.6.1 (versionCode 10), all in `Motion.java` plus the water line in `Ink.WaterLine`:

- **Water line** (`Ink.WaterLine`, home): drawn by hand only on the first look of the day (greeting settles in after the pen); every return to home starts a 14 s tide that eases in and back to rest (~30 fps, stops on pause / out of view); coming back from the assistant or an answer sends a ripple from the pebble end; touching the line ripples from the finger without taking the long-press.
- **Press** (`Motion.pressable`): pills, pebbles, What's new arrows and report segments press into the paper (scale 0.96/0.92, shadow lowers) and spring back; pebbles give a key tick.
- **Listening** (`Motion.Listening`, assistant and report): ink rings spread from the mic pebble on the parent's overlay, driven by the recorder level (fast attack, slow release; a slow breath ring when quiet); the pebble swells slightly. Transcribing breathes the pebble; it settles back when the words land.
- **Thinking**: "Thinking…" breathes while the model runs.
- **Pages** (`Motion.enter` from `MainActivity.screen`): shared-axis fade and rise; first page after launch is instant.
- **What's new** (`WhatsNew.Card`): sheet rises, steps slide from the arrow's side, closes by sliding down.
- **Haptics**: CONFIRM when an action opens an app or a report is sent, REJECT when a request fails.
- Remove animations (animator scale 0): no motion anywhere; verified on the emulator.
- Docs: DESIGN.md (water line, new Motion section, do/don't), README, implementation.md; What's new entry `0.6.1-ink-that-moves` (icon `wave`).

Validated: assembleDebug + lintDebug (no new warnings), backend tests 16/16, smoke-android.py passes including STILL_TEST_DICTATION=1 (on emulator-5556; emulator-5554 was being driven by another worktree's smoke at the same time). Recordings in `.impeccable/review/` (gitignored). Voice-driven ring intensity could not be exercised with a real voice on the emulator (host mic silent); check on the phone.
