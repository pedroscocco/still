---
# still-92nx
title: Keyboard stops showing anywhere in Still, even on the report page
status: completed
type: bug
priority: high
created_at: 2026-11-21T20:36:19Z
updated_at: 2026-11-21T20:36:50Z
---

Phone report 36c604f6-f06b-4445-86f9-eadaf276a314 (0.10.1, SwiftKey). Evidence from the phone's dumpsys input_method ImeTracker (read-only): at 20:32:46 Still's TYPE_SHOW failed (SHOW_SOFT_INPUT PHASE_CLIENT_VIEW_SERVED), then a TYPE_HIDE from Still via HIDE_SOFT_INPUT_BY_INSETS_API sat at PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES and timed out after 10006 ms; also SHOW_SOFT_INPUT_BY_INSETS_API aborted (PHASE_SERVER_ABORT_SHOW_IME_POST_LAYOUT). Report page opened with no report_keyboard event. Suspects: controlled IME insets animations added in 0.9.7 (shortcut sheet riding the keyboard) and the report thumbnail expand (0.9.8) leaving the window's requested IME visibility stuck hidden.

## Checklist

- [x] Find every place Still shows/hides the IME or controls its insets
- [x] Read the report's log (36c604f6) for the failure mode
- [x] Try to reproduce on own emulator (sheet Back/swipe-down/Home mid-motion, add mode, app from sheet + home gesture, screen off/on, T on home, report page, slow IME)
- [x] One checked way to show/hide the keyboard (`Keyboard`), used everywhere
- [x] Recovery: fallback after ~1 s, refocus when the window lost input focus, `ime_show_failed` / `ime_show_recovered`
- [x] Smoke check (`scripts/smoke-keyboard.py`)
- [x] check-motion on the sheet and the report fold (before/after)
- [x] What's new entry, docs
- [x] Validations, smoke-android.py, smoke-report.py

## Summary of Changes

Root cause, as far as the evidence goes: the phone's log shows that from the first sheet open after returning home (20:31:19), every field was "not served" by the input method, and the report page never got window focus. In other words, Android had left Still's windows without input focus. The insets-API shows were then aborted on the server, and the hides timed out. This is not a stuck requested-hidden state or an unfinished controller: Still uses no `controlWindowInsetsAnimation`, and requested visibility toggled normally. It could not be reproduced on the emulator (Gboard, API 36, Still as home, gesture nav), so the trigger is unconfirmed.

- New `Keyboard` (show/hide/cancel): show after window focus via `WindowInsetsController.show(ime())`; if no IME insets within ~1 s, log `ime_show_failed` (where, window focused?, field served?), retry with `showSoftInput` (restartInput if not served), and if the window has no input focus while MainActivity is resumed, `moveTaskToFront` on Still's own task (new permission `REORDER_TASKS`). Logs `ime_show_recovered` or `… gave up`. Any hide, pause or stop cancels a pending show.
- All callers moved to it: composer, shortcut sheet and add mode, report note (now asked at `onStart` and waits for focus, so a missing focus is detected and logged), Vocabulary, Voice samples.
- Debug hook `--ei debugImeDrop N`; `scripts/smoke-keyboard.py` runs the report's sequence and checks `mInputShown` on the sheet, composer and report page, plus a lost request's recovery.
- check-motion: sheet open + Back and report thumbnail open + fold traced before and after on the same emulator. Each motion has a single speed peak, with no new flags beyond the emulator frame gaps that show in both runs. With animations off the sheet lands with the keyboard up.
- What's new 0.10.2 entry (icon wave, report 36c604f6); docs/implementation.md (Keyboard), docs/validation.md.
