---
# still-is4d
title: Use the better transcription on home, composer, report and dictate anywhere
status: in-progress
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

- [ ] `Transcribe` takes a whole `Vad.Clip` (no second VAD pass), reports a failed on-device decode, logs `<path>_tier`
- [ ] Home listen: final text from the tier; one calm swap from the preview (transcribe, then tidy, then one swap)
- [ ] Home T: the late fill comes from the tier; one swap; typed text wins, "Also heard … Add"
- [ ] Composer dictation uses the tier
- [ ] Report dictation uses the tier; one swap from the preview
- [ ] Dictate anywhere inserts the tier result
- [ ] Status reads as one wait: "Transcribing…" then "Tidying up…"
- [ ] Debug stand-in for the speech model so smoke tests reach every entry point
- [ ] Smoke: each entry point with the tier on, off and failing; silence uploads nothing; signed out and offline go on-device quickly
- [ ] check-motion on the home swap (before/after) and by eye
- [ ] Docs (implementation.md, DESIGN.md if text changes), What's new entry updated
- [ ] Validations: unit tests, assembleDebug + lintDebug, smoke-android, smoke-report, smoke-transcribe
