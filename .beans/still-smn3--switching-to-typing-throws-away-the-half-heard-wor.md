---
# still-smn3
title: Switching to typing throws away the half-heard words instead of overwriting what I type
status: completed
type: bug
created_at: 2026-11-20T12:10:27Z
updated_at: 2026-11-20T12:10:27Z
---

Phone report b311c0c6-3760-4c83-b99d-06df4cc266d2 (0.9.4). To type a few letters to open an app, Pedro taps the home button then T fast. Seconds later the speech model loads, transcribes the ~3 s of near-silence into nonsense ('Oh, that's—yeah.', 'Tidied up.') and replaces what he already typed. Telemetry: home_listen → home_listen_type 100 ms later → speech_model_loaded ~3 s → home_listen_heard 3.1 s audio. Also wants a quicker one-step way to type a few letters to open an app.

## Checklist

- [x] Reproduce on own emulator (listen, T at once, type while the model loads)
- [x] Typed text wins: a late transcript never changes an edited composer (offer or drop)
- [x] T before speech or within ~1 s: stop, discard audio, empty composer with keyboard
- [x] Near-silence is never transcribed (home listen, composer, report, dictate anywhere)
- [x] Find field in the shortcut sheet (AppMatch, block-aware launch, Ink.search, not auto-focused)
- [x] Unit tests (speech check, typed text wins)
- [x] What's new 0.9.5 entry with screenshot; DESIGN.md and docs
- [x] Validations: assembleDebug + lintDebug, unit tests, backend tests, smoke-android.py

## Summary of Changes

- **Cause:** `typeInstead` treated the empty "words so far" as a prefix of the late transcript, so the transcript replaced whatever had been typed. Parakeet also turned near-silence into made-up phrases (reproduced on the emulator: typed "te" became "Yeah.").
- **Typed text wins** (`Listen.late`): a late transcript fills the composer only if it's untouched. Once you type, the wait ends (send works) and any extra words are only offered as a quiet "Also heard “…”. Add" link.
- **T before speech, or within 1 s** (`MainActivity.TYPE_GRACE_MS`; the `Speech` count is fed by recorder levels, so it works while the model loads): the listen is cancelled, the audio dropped untranscribed, and the composer opens empty with the keyboard up.
- **No transcription of silence**: new `Speech` class (VOICE 0.035, at least 3 voiced 100 ms chunks). `Dictation.transcribe` returns "" for clips without voice, without loading the model (`dictation_silent`). `Listen` won't transcribe or guess a phrase without voice, and the quiet-microphone retry over the whole recording is gone. Covers home, composer, report and dictate anywhere. `*_heard` now logs seconds of voice and peak level.
- **Find field in the shortcut sheet**: `Ink.search` "Find an app", not focused on open. While typing, up to 5 `AppMatch` results replace the grid and open through `host.launch` (block gate). Go opens the first match. The sheet sits on the keyboard (IME inset).
- Tests: new `SpeechTest`; `LongDictationTest` updated for the simpler `forgettable`. What's new 0.9.5 entry with `shortcuts-find.jpg`. DESIGN.md and docs updated.
- Shared code touched: `Dictation.transcribe` (silence gate) and `Listen` (also used by the report).
