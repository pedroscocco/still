---
# still-9djg
title: 'Hear whispers: Silero voice detection, fixed gain, whole-clip final transcript'
status: completed
type: task
priority: normal
created_at: 2026-11-21T15:18:15Z
updated_at: 2026-11-21T16:01:23Z
parent: still-k0w6
---

Phase 1, tasks 1-3. Plan: docs/notes/2026-11-21-voice-research.md

## Checklist

- [x] Silero VAD (bundled `silero_vad.onnx`, pinned SHA-256) replaces the level gate in `Speech` and `Listen.Cutter`: 0.3 threshold, 250 ms minimum speech, 600 ms silence ends a phrase, 450 ms padding
- [x] Quiet between phrases kept (whole up to 2 s, longer gaps shortened to the padding); only speech kept for 10-minute reports
- [x] `Conditioning`: DC removal, 98th-percentile frame-peak level, gain min(8, 0.85/level), tanh limiter; raw audio untouched
- [x] Live phrases use the gain of the speech so far; the final pass uses the whole clip
- [x] Whole-clip final transcript on home and in the report, chunked at pauses into ≤30 s pieces
- [x] Raw VAD-trimmed speech exposed for cloud transcription (`Vad.Clip.pcm()`, `Listen.speech()`, `Vad.trim`)
- [x] Diagnostics: VAD speech seconds, level seconds, gain (never words or audio)
- [x] Unit tests, plus on-device fixtures (whisper, noise, digital silence, tap) with the real model
- [x] Emulator: quiet whisper and two-sentence WAVs on home and in the report; noise and silence give "Didn't catch anything"
- [x] smoke-android.py, smoke-report.py, AGENTS.md validations
- [x] Listening visuals checked before/after (frames and gfxinfo)
- [x] Docs (implementation.md), code comments, What's new entry

## Summary of Changes

- New `Vad.java`: Silero through sherpa-onnx's `Vad.compute`, scoring a copy boosted by the running `Conditioning` gain (Silero alone scores a −50 dBFS whisper as silence). Falls back to the old level gate, unboosted, if the model can't load. `Vad.Clip` keeps the raw speech (padding, short gaps whole, long gaps shortened) and chunks it at pauses into ≤30 s pieces; `Vad.Tracker` combines `Speech` and `Clip` and tells the recorder what it can forget.
- `Speech.java` is now the segmenter on Silero scores (pure). `Conditioning.java` is new (pure; the meter is a 400-bin log histogram so the gain can update every 32 ms window).
- `Listen.java`: Silero runs from the first moment while Parakeet loads on its own thread; live phrases are previews; the final text is the whole kept clip (`Dictation.transcribe(Context, Vad.Clip, name)`). `Listen.heard()` (Silero) replaces the level count in `MainActivity.typeInstead` (a small change outside my files). `Listen.speech()` exposes the raw clip.
- `Dictation.java`: composer and dictate anywhere use `Vad.trim`, then the same whole-clip path. `decode()` is now package-private and has no voice check of its own.
- Deviation from the plan: the silence floor for the gain is 0.001 (−60 dBFS), not 0.005. At 0.005 a −50 dBFS whisper is never boosted, and Silero can't hear it. Noise is gated by Silero, not by the floor.
- Build: the Silero model is fetched into `android/app/libs/vad/` at a pinned hash; the androidTest uses the platform test runner (no new dependencies).
- Results (emulator, synthetic TTS whispers): −49 dBFS sentence 100% → 0% WER; two sentences at −47 dBFS 100% → 14% (both sentences in the final); research clip pq8 (Pedro's level) 34% → 25%; pq14 31% → 25%; three sentences at −52 dBFS 100% → 73% (only one sentence heard: too quiet even at 8×). Noise, digital silence and a tap give nothing.
- Deferred to still-hbm8: the final decode time on long reports and for tuning on real whispers.
