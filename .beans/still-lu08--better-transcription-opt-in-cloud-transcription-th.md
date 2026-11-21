---
# still-lu08
title: 'Better transcription: opt-in cloud transcription through the ChatGPT sign-in'
status: in-progress
type: task
priority: normal
created_at: 2026-11-21T15:18:15Z
updated_at: 2026-11-21T15:19:05Z
parent: still-k0w6
---

Phase 2, task 4 (engine, encoding, toggle, fake server). Plan: docs/notes/2026-11-21-voice-research.md

## Checklist

- [ ] `ChatGpt.transcribe`: multipart POST to /backend-api/transcribe as Codex does, graceful 4xx/429/5xx/timeouts
- [ ] `Transcribe.java`: tiers (cloud if on, signed in, online; else on-device), budget 2 s + 30 ms/s, callback with text and tier
- [ ] Encoding: AAC/M4A 32 kbps mono via MediaCodec + MediaMuxer, WAV fallback, behind an interface
- [ ] Hallucination guard: no upload without speech; drop account name, short sign-offs, implausibly long results
- [ ] Settings › Dictation: "Better transcription" (off by default) with the privacy line; checked on the emulator
- [ ] Fake `/backend-api/transcribe` and a smoke check through a debug hook
- [ ] Diagnostics `dictation_cloud` (status, ms, seconds, chars, fallback reason; never words or audio)
- [ ] Unit tests (multipart body, WAV, routing, budget, guard)
- [ ] Docs: implementation.md (Dictation, clean-up "never audio" sentence), README
- [ ] What's new entry (0.10.0) with a screenshot of the setting
- [ ] Validations: backend tests, assembleDebug + lintDebug, unit tests
