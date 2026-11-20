---
# still-gv58
title: 'Report screen: easier to use, text first, screenshot optional'
status: completed
type: bug
priority: normal
created_at: 2026-11-20T08:35:42Z
updated_at: 2026-11-20T09:18:33Z
---

Phone report 80b13f8b-937e-4026-bd29-6d969bb14e90 (0.9.2). Screen turns off while dictating and cuts speech (dictation also has a 120 s cap; both of Pedro's dictations ran ~104-120 s). Text box too small. 4-way kind toggle takes too much room. Big screenshot-off button should be an icon. Screenshot area takes half the screen even when off. Start with screenshot off? Let the annotated screenshot be minimised; the text is as important.

## Checklist

- [x] Keep the screen on while recording and transcribing (FLAG_KEEP_SCREEN_ON on the dialog window, cleared after)
- [x] Dictation past 2 minutes: report listens phrase by phrase (Listen) up to 10 min; recorder forgets transcribed audio
- [x] Clean-up timeout scales with length (Cleanup.budget: 3 s + 4 ms/char past 200, max 25 s)
- [x] Note takes most of the page
- [x] Compact kind chip with a small popup list
- [x] Screenshot off by default; icon toggle; thumbnail that expands to markup and folds back (Done/Back)
- [x] Sends correctly with and without screenshot (smoke-report.py covers both)
- [x] Before/after screenshots at phone size, keyboard up, dark mode
- [x] What's new entry 0.9.3 with image (report-text-first.jpg)
- [x] Docs (DESIGN.md, docs/implementation.md)
- [x] Validations: assembleDebug, lintDebug, unit tests, backend tests

## Summary of Changes

- `ReportDialog`: rebuilt text first. The note fills the page; one row at the foot holds a kind chip (opens a small list of the four kinds), a picture icon that adds/removes the screenshot (off by default), the mic pebble and Send. An added screenshot is a 104dp thumbnail ("Screenshot added", "Tap it to mark what's wrong"); tapping it opens the full markup (Pen/Circle/Undo, Done), Done or Back folds it back. Dictation now uses `Listen` (diagnostics `report_listen`), so words land phrase by phrase, runs up to 10 min, keeps the screen on while recording/transcribing, and Send waits for the words. Debug `debugReportTranscribe` plays the WAV through the same path.
- `Dictation`: `Recorder(maxSeconds, …)` (`MAX_SECONDS` 120 default, `LONG_SECONDS` 600), backed by a pure `Buffer` with `forget()` so a long recording only holds the phrase in progress.
- `Listen`: forgets transcribed audio (keeps the last 2 min while nothing's been heard, for the quiet-mic retry); optional diagnostics name (home stays `home_listen`). Shared with home talk: additive change, home behaviour unchanged apart from lower memory on long listens.
- `Cleanup`: `budget(chars)` replaces the fixed 3 s timeout; main-thread Handler made lazy so it's unit-testable.
- Icons `ic_shot`, `ic_chevron_down` via `scripts/ink-icons.py`.
- Tests: `LongDictationTest` (buffer forgetting over 10 min, positions, Listen.forgettable, Cleanup.budget). `smoke-report.py` updated for the new flow and now also sends a note-only report (asserts no images); also made its pairing/typing steps robust on a slow emulator.
- Verified on emulator: 146 s spoken WAV transcribed in full (149 s audio, 2,531 chars, ending intact) with a 15 s screen timeout; screen stayed awake throughout and slept normally after. Not tested: a real device's screen timeout and real microphone; the emulator used Parakeet v2 files in place of v3 for that run.
