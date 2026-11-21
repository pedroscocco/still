---
# still-is4d
title: Use the better transcription on home, composer, report and dictate anywhere
status: completed
type: task
created_at: 2026-11-21T15:18:23Z
updated_at: 2026-11-21T15:18:23Z
parent: still-k0w6
blocked_by:
    - still-9djg
    - still-lu08
---

Phase 2, task 5 (wiring). Plan: docs/notes/2026-11-21-voice-research.md

## Checklist

- [x] `Transcribe` takes a whole `Vad.Clip` (no second VAD pass), reports a failed on-device decode, logs `<path>_tier`
- [x] Home listen: final text from the tier; one calm swap from the preview (transcribe, then tidy, then one swap)
- [x] Home T: the late fill comes from the tier; one swap; typed text wins, "Also heard … Add"
- [x] Composer dictation uses the tier
- [x] Report dictation uses the tier; one swap from the preview
- [x] Dictate anywhere inserts the tier result
- [x] Status reads as one wait: "Transcribing…" then "Tidying up…"
- [x] Debug stand-in for the speech model so smoke tests reach every entry point
- [x] Smoke: each entry point with the tier on, off and failing; silence uploads nothing; signed out and offline go on-device quickly
- [x] check-motion on the home swap (before/after) and by eye
- [x] Docs (implementation.md, DESIGN.md if text changes), What's new entry updated
- [x] Validations: unit tests, assembleDebug + lintDebug, smoke-android, smoke-report, smoke-transcribe

## Summary of Changes

- **Transcribe** gained `recording(context, samples, name, done)` (Silero trims a whole recording, then the tiers) and `transcribe(context, clip, name, device, done)` (the kept `Vad.Clip`: the cloud gets the raw clip, the on-device fallback decodes the same clip, with no second VAD pass). An empty clip returns at once with nothing uploaded. `Result.failed` marks a failed on-device decode ("Couldn't transcribe that."). Each path logs `<path>_tier` (`home_listen`, `report_listen`, `dictation`, `dictate_anywhere`) with the tier, the fallback reason and the character count, never words.
- **Listen** (home and report): the final text comes from the tiers; `cancel()` also cancels a pending cloud request; `<name>_heard` adds the tier.
- **Home send:** the preview stays through "Transcribing…" and then "Tidying up…" (one breath, which carries on as "Thinking…"), then changes once to the final, tidied text.
- **Home T:** "Transcribing…" in the composer. If the field is untouched it changes once to the final text, tidied first (now also when the transcript equals the carried words). If you typed, "Also heard … Add" offers the rest. `Listen.after` ignores punctuation and case, so cloud text still matches the preview.
- **Composer** and **dictate anywhere** insert the tier's text, then the vocabulary pass and clean-up as before. **Report:** the preview stays in the locked note through the wait, then changes once with the existing fade.
- **Debug:** `files/fake-parakeet.txt` stands in for the speech model (`Dictation.DEBUG_FAKE_MODEL`); `--ez debugCloud true|false`; `debugTranscribe` opens a fresh composer; `Motion.trace` of `hello_alpha` and `hint_alpha` during a home listen.
- **Tests:** `smoke-transcribe.py` now drives home send, home T, the composer, the report and dictate anywhere (Contacts) with the tier off, on, and failing (500 → on-device), plus silence (nothing uploaded), signed out and airplane mode. Unit tests cover `Listen.late` with cloud punctuation. The `uiautomator dump` retry in `smoke-android.py` is a small shared-code change.
- **Docs:** implementation.md (Talking on home, Better transcription, Clean-up, Dictate anywhere), DESIGN.md (one wait, one swap); the What's new entry `0.10.0-better-transcription` now describes the working feature.
- **Follow-up:** still-pkm8 (emulator AAC encode time, the pre-existing double fade at listen start, the Contacts Company field, the order of the swap and "Thinking…").
