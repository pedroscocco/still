---
# still-e8oy
title: Voice sample recorder and Mac benchmark
status: completed
type: task
priority: normal
created_at: 2026-11-21T15:18:23Z
updated_at: 2026-11-21T16:43:08Z
parent: still-k0w6
blocked_by:
    - still-9djg
---

Phase 2.5, task 9. Pedro offered to record 20-30 samples with typed references. Plan: docs/notes/2026-11-21-voice-research.md

## Checklist
- [x] Backend: POST/GET /v1/voice-samples (auth like reports, .local/voice-samples, 2 min + size limit), tests
- [x] scripts/inspect.mjs samples
- [x] Phone: Settings › Dictation › "Record voice samples" page (raw WAV via Dictation.Recorder, tags, reference, Send, count, next flow, on-device draft)
- [x] Check the page by eye on the emulator, light and dark; motion of the rings checked by screenshot burst
- [x] Round trip emulator → local companion
- [x] scripts/voice-bench.mjs + Python helper (variants a, b, c opt-in, d vocabulary, e clean-up opt-in), WER per sample/tag/average, vocabulary hit rate, latency, table + JSON
- [x] Shared fixture: Java and the bench ports agree (vocabulary, speech segments, gain)
- [x] Bench run on synthetic `say` whisper clips (a, b, d only, no uploads)
- [x] What's new entry (0.10.0) with screenshot
- [x] docs/implementation.md
- [x] Validations: backend tests, assembleDebug + lintDebug
- [x] Delete AVD

## Summary of Changes
- **Phone** (new classes plus a small MainActivity hook): `VoiceSamplesPage` (Settings › Dictation › Record voice samples) and `VoiceSamples` (raw WAV, payload). It records with `Dictation.Recorder`, keeps the raw audio, offers a clearly marked on-device draft, and sends to `POST /v1/voice-samples`. Tags carry over to the next sample, and the page clears after Send. MainActivity: one Settings row, the page method, and forwarding of leave/pause and the mic permission. Api: 60 s read timeout for this route.
- **Companion:** `backend/samples.mjs`. It checks the WAV (16 kHz mono 16-bit, 0.5 s to 2 min) and stores `.local/voice-samples/<id>.wav` + `.json` (mode 600), leaving them out of diagnostics. `GET` lists samples, and `?summary=1` returns the count. `inspect.mjs samples` added; tests in `backend/test/samples.test.mjs`.
- **Bench:** `scripts/voice-bench.mjs` (setup / run / synth) and `scripts/voice-bench.py` (line-for-line ports of Speech, Conditioning, Vad.Tracker/Clip, the old gate and the old cutter, with Silero via onnxruntime). `scripts/bench/vocabulary.mjs` ports Vocabulary. Cloud (--cloud) and clean-up (--cleanup) are opt-in and mirror Transcribe's guard and budget and Cleanup's prompt (read from Cleanup.java), accept and budget. A shared fixture `scripts/fixtures/voice-bench-cases.json` is checked by Java (`VoiceBenchFixtureTest`), Python (--self-test) and Node (`voicebench.test.mjs`).
- **Verified:** round trip from emulator 5556 to a local companion on port 9157, with stored audio bit-exact against the input. Synthetic run: pooled WER 32% (old gate) and 33% (old cutter) against 18% (Silero + gain); −20 dB whispers came out empty with the old gate and 27–43% WER with b. On the same WAV, the Mac's b matched the emulator's on-device draft word for word.
- **Not tested:** cloud and clean-up variants (no uploads, by brief), a real microphone (the debug WAV hook was used), and Pedro's phone. Deferred to the follow-up bean "Score Pedro's first voice samples and choose dictation defaults" (still-281t).
