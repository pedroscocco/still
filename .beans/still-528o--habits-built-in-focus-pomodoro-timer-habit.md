---
# still-528o
title: 'Habits: built-in focus (Pomodoro) timer habit'
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T12:57:03Z
parent: still-v7dn
blocked_by:
    - still-ti34
---

- [x] A focus timer in Still that counts toward a habit
- [x] FOCUS_MINUTES kind and FocusSource (minutes stored per habit and day, reported through the contract)
- [x] Timer: 25 min or a custom length, from the Habits row and the block screen
- [x] Keeps running outside Still: ongoing countdown notification with Stop, exact end alarm
- [x] Minutes counted on completion; stopped early counts whole minutes; split across midnight
- [x] Calm chime (and vibration) at the end
- [x] Full-screen focus view with an ink ring; Back leaves it running
- [x] Unit tests for minute accounting
- [x] Emulator: 1-minute session counted with Still in the background, habit ticked; Stop from the notification; block screen path
- [x] What's new entry 0.9.0-focus with screenshot
- [x] Docs (implementation, DESIGN, PRODUCT)
- [x] Do Not Disturb deferred to a follow-up bean (Focus: optional Do Not Disturb while focusing)

## Summary of Changes

New habit kind **Focus minutes** (`Habit.Kind.FOCUS_MINUTES`, default 25) counted by Still's own focus timer.

- `FocusSource` (new): always available; keeps minutes per habit and local day in the `focus` preferences; `refresh` settles an overdue session, then reports today and yesterday. Pure accounting (`counted`, `byDay`, `Ledger`) unit-tested in `FocusSourceTest`.
- `Focus` (new): one session at a time, stored as start + length. No foreground service: the ongoing notification uses the system count-down chronometer (with Stop), and one exact alarm (`USE_EXACT_ALARM`, inexact fallback) ends it, counts the minutes and posts "Focus done" with a soft two-note chime (`res/raw/focus_chime.ogg`, `scripts/focus-chime.py`) on a channel that follows Do Not Disturb. Anything that reads an overdue session settles it, so a lost alarm (reboot) still counts. Stopped early counts whole minutes. `POST_NOTIFICATIONS` asked on first Start; without it the timer still counts and the end only vibrates.
- `FocusActivity` (new): full-screen focus view: hand-drawn ink ring draining clockwise, mono time, 25 min / own length segmented choice, Start; Stop with a confirmation; done state pours ink, presses a check in, spreads one ring. Back leaves it running.
- Manifest: `POST_NOTIFICATIONS`, `USE_EXACT_ALARM`, `VIBRATE`, `FocusActivity`, `Focus$Receiver`.

Shared files touched (small, additive): `Habit` (one enum value + javadoc), `HabitSources` (map + `all()`), `HabitsPage` (focus row tap opens the timer; `focusLine` status), `BlockScreen` (focus row opens the timer; waits until back before opening the app), `AndroidManifest.xml`, `entries.json`, docs/implementation.md, DESIGN.md, PRODUCT.md.

Not tested: real phone (Pixel 9a), audible chime (emulator ran with no audio; channel sound verified via dumpsys), reboot mid-session, Doze timing over 25 real minutes, dark theme of the focus view.
