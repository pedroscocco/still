---
# still-2lwd
title: Voice input in the bug report dialog
status: completed
type: feature
tags:
    - report
created_at: 2026-11-15T12:58:05Z
updated_at: 2026-11-15T15:45:00Z
---

Phone report 4b9dc3d8-0b64-40b2-b213-04a169a84391 (0.4.1).

- [x] Mic in ReportDialog, same look and behaviour as the assistant's (tap to start/stop, appends to the note)
- [x] Speech model not downloaded: reuse the assistant's download prompt; progress shown in the dialog
- [x] Microphone permission requested from the dialog (request code 3, forwarded by MainActivity)
- [x] Debug hook `debugReportTranscribe` for emulator tests
- [x] Docs, What's new entry (0.5.1) with screenshot

## Summary of Changes

`ReportDialog` has a round mic next to Send that reuses `Dictation` and the `ic_mic`/`ic_stop` drawables: outlined while idle, filled with a stop icon (pulsing with the input level) while listening, dimmed while transcribing. The transcription is appended to whatever is in the note. Without the model, the mic opens the assistant's download prompt (`MainActivity.offerDownload`) and the dialog shows download progress and "Speech model ready". The dialog asks for RECORD_AUDIO itself; `MainActivity` forwards the result (code 3) and progress to the open dialog. Recording stops if the dialog closes. The compose row is no longer baseline-aligned, so Mic and Send stay at the bottom as the note grows. Debug builds accept `debugReportTranscribe` (opens a report, or appends to the open one). Tested on a separate emulator: download prompt and progress, permission prompt, listening and stop, and real transcription of `scripts/fixtures/dictation.wav` appended after typed text. Lint, assembleDebug and backend tests pass.
