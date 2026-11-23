---
# still-kft9
title: Hold the stop button to save what I just said as a voice sample
status: completed
type: feature
priority: normal
created_at: 2026-11-23T08:56:55Z
updated_at: 2026-11-23T09:32:51Z
parent: still-k0w6
---

From report 3a3ff5dc. While dictating (report page, composer, home), long-pressing the stop button stops and turns that recording into a voice sample, with what was heard pre-filled for Pedro to correct before sending. Where there's no stop button with live text (e.g. the dictation pebble in other apps), a long press after the words land offers the same for the last recording.

- [x] Keep the last dictation's audio briefly on the phone
- [x] Long-press stop → sample page prefilled with audio and heard text
- [x] Same after the fact for the pebble
- [x] What's new

## Summary of Changes

- **Hold stop** on the report page, in the composer, and the T on home: stops as a tap would, the words land, then after a 450 ms beat `SampleActivity` (new, own screen over the page) opens `VoiceSamplesPage` with that recording as the take and the tier's transcript in "What you said", marked to correct. Sending it unchanged asks once more. After Send: "Sent to your Mac." and it closes. Report and composer underneath stay intact.
- **Pebble**: holding the resting pebble within 2 minutes of its words landing (`DictateService.SAMPLE_WINDOW_MS`) opens the same screen in its own task (Back returns to the other app). Why this design: it's the same gesture as the stop button, adds nothing visible over other apps after every dictation (calm), What's new explains it, and TalkBack offers it as the pebble's long-press action only while it applies. A hold with nothing to save is an ordinary press, and dragging still works.
- **`LastTake`** (new): only the last dictation, in `noBackupFilesDir/last-take/` (wav + json with surface, tier, fallback, raw/speech, heard text). Dropped at each dictation start, after 10 minutes (on read, by timer, at app start) and after Send. Kept from `Transcribe.recording` (composer, pebble) and `Listen` (report, home). `Dictation.Recorder.tape()` keeps the raw first 2 minutes because Listen's buffer forgets. Longer reports keep only Silero's speech if it fits.
- **Companion**: `POST /v1/voice-samples` accepts and stores `origin {surface, tier, fallback?, audio, at?}`, validated. `inspect.mjs samples` shows it.
- **Motion**: `Motion.Listening` no longer overrides the press scale while the button is pressed (the hold made the 0.92 → 1.06 fight visible). The status under Send scrolls into view (jumps with Remove animations on).
- Debug hook `files/composer-dictation.wav` for the composer's microphone. Debug traces `talk_scale`/`talk_alpha` (report) and `sample_scroll`.
- Tests: `LastTakeTest`, backend `origin` test. Emulator: all four surfaces held → prefilled sample page, Send → sidecar with origin, take deleted after Send, dropped at the next dictation, works with Remove animations on.
- Docs: implementation.md (Voice samples, HTTP contract, `_heard`). What's new 0.10.4 `hold-for-sample` crediting report 3a3ff5dc.

Not tested: on a real phone (real microphone, real finger, haptics, 120 Hz); the TalkBack long-press action on the pebble; the 10-minute timer firing (logic unit-tested); a report over 2 minutes falling back to kept speech (unit-tested via `pick`, not end to end).
