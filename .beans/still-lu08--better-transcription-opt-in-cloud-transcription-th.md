---
# still-lu08
title: 'Better transcription: opt-in cloud transcription through the ChatGPT sign-in'
status: completed
type: task
priority: normal
created_at: 2026-11-21T15:18:15Z
updated_at: 2026-11-21T15:48:02Z
parent: still-k0w6
---

Phase 2, task 4 (engine, encoding, toggle, fake server). Plan: docs/notes/2026-11-21-voice-research.md

## Checklist

- [x] `ChatGpt.transcribe`: multipart POST to /backend-api/transcribe as Codex does, graceful 4xx/429/5xx/timeouts
- [x] `Transcribe.java`: tiers (cloud if on, signed in, online; else on-device), budget 2 s + 30 ms/s, callback with text and tier
- [x] Encoding: AAC/M4A 32 kbps mono via MediaCodec + MediaMuxer, WAV fallback, behind an interface
- [x] Hallucination guard: no upload without speech; drop account name, short sign-offs, implausibly long results
- [x] Settings › Dictation: "Better transcription" (off by default) with the privacy line; checked on the emulator
- [x] Fake `/backend-api/transcribe` and a smoke check through a debug hook
- [x] Diagnostics `dictation_cloud` (status, ms, seconds, chars, fallback reason; never words or audio)
- [x] Unit tests (multipart body, WAV, routing, budget, guard)
- [x] Docs: implementation.md (Dictation, clean-up "never audio" sentence), README
- [x] What's new entry (0.10.0) with a screenshot of the setting
- [x] Validations: backend tests, assembleDebug + lintDebug, unit tests

## Summary of Changes

- `ChatGpt.transcribe(Context, byte[], String)` (plus a timeout/handle overload): multipart `POST https://chatgpt.com/backend-api/transcribe`, built byte for byte the way openai/codex `codex-rs/backend-client/src/client.rs` `transcribe_audio` does it (commit 83c46d0, cited in the code). It reuses `fresh()` (refreshing once on a 401), and sends `Authorization`, `ChatGPT-Account-Id` and `User-Agent: codex-cli`. Every failure (signed out, HTTP 4xx/429/5xx, timeout, network error, bad JSON) becomes a `TranscribeFailed` with a short reason. Also adds `ChatGpt.fullName` for the guard.
- New `Transcribe.java`: `transcribe(context, speech16kFloats, voiceSeconds, done)` returns a canceller and calls back once on the main thread with `Result{text, tier CLOUD|DEVICE, fallback reason}`. The cloud is used only if the setting is on, the user is signed in and online, and voice ≥ 0.3 s. Budget: 2 s + 30 ms per second of audio, counted from the start of the upload (on a loaded emulator, encoding alone took 1–2.8 s, so it's timed separately and logged). AAC-LC/M4A 32 kbps mono through MediaCodec + MediaMuxer, falling back to WAV, behind the `Encoder` interface. The guard rejects a result that is empty, only the account name or first name, a sign-off with < 3 s of voice, or > 25 chars/s + 20; a rejected result falls back to the on-device tier. `dictation_cloud` diagnostics hold the status, ms, seconds, chars, format and encode ms, never words.
- Settings › Dictation: a "Better transcription" switch, off by default, with the 30-day privacy line. The model line drops "Audio never leaves the phone" while the switch is on.
- The debug hook `debugTierTranscribe` (+ `--ef debugVoiceSeconds`) writes `files/tier-transcribe.json`. The fake `/backend-api/transcribe` and `/fake/transcribe-mode` are in `scripts/fake-responses.mjs`. New `scripts/smoke-transcribe.py`.
- Unit tests `TranscribeTest` cover the multipart body, the extensions, the WAV header, the routing, the budget and the guard.
- Docs: implementation.md (new paragraph; the clean-up "never audio" sentence now says audio leaves only with Better transcription), validation.md, README. What's new entry 0.10.0 with `better-transcription.jpg`.
- Shared files: the only change to `MainActivity` is additive (the settings switch and the debug hook). Speech/Listen/Dictation/Vad/Cleanup are untouched. The `Dictation.java`/`Listen.java` header comments ("Audio never leaves the phone") still describe on-device Parakeet correctly and are left for still-9djg/still-is4d.
- Not wired into home, composer, report or dictate anywhere (still-is4d). The What's new entry describes the switch; the coordinator may want to hold it until still-is4d ships, because the switch has no effect on talking yet.
