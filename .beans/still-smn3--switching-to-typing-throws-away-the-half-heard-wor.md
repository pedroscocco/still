---
# still-smn3
title: Switching to typing throws away the half-heard words instead of overwriting what I type
status: in-progress
type: bug
created_at: 2026-11-20T12:10:27Z
updated_at: 2026-11-20T12:10:27Z
---

Phone report b311c0c6-3760-4c83-b99d-06df4cc266d2 (0.9.4). To type a few letters to open an app, Pedro taps the home button then T fast. Seconds later the speech model loads, transcribes the ~3 s of near-silence into nonsense ('Oh, that's—yeah.', 'Tidied up.') and replaces what he already typed. Telemetry: home_listen → home_listen_type 100 ms later → speech_model_loaded ~3 s → home_listen_heard 3.1 s audio. Also wants a quicker one-step way to type a few letters to open an app.

## Checklist

- [ ] Reproduce on own emulator (listen, T at once, type while the model loads)
- [ ] Typed text wins: a late transcript never changes an edited composer (offer or drop)
- [ ] T before speech or within ~1 s: stop, discard audio, empty composer with keyboard
- [ ] Near-silence is never transcribed (home listen, composer, report, dictate anywhere)
- [ ] Find field in the shortcut sheet (AppMatch, block-aware launch, Ink.search, not auto-focused)
- [ ] Unit tests (speech check, typed text wins)
- [ ] What's new 0.9.5 entry with screenshot; DESIGN.md and docs
- [ ] Validations: assembleDebug + lintDebug, unit tests, backend tests, smoke-android.py
