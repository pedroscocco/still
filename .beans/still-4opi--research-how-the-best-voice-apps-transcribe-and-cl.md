---
# still-4opi
title: 'Research: how the best voice apps transcribe and clean up, and a plan for Still'
status: completed
type: task
priority: normal
created_at: 2026-11-21T15:05:38Z
updated_at: 2026-11-21T15:17:27Z
parent: still-k0w6
---

Research step for the voice epic. Output a design doc with findings, sources and a phased plan.

## Summary of Changes

Design doc: `docs/notes/2026-11-21-voice-research.md`. No app code was changed.

- Pedro's diagnostics and a replay on the Mac with the same Parakeet model show that Still's level gate (`Speech.VOICE`, about −44 dBFS) and phrase cutter throw away whispered speech. On a quiet whispered clip, the word error rate went from 22% (whole clip) to 47% (cutter). Two levels quieter, the gate rejected speech that Parakeet transcribes after a gain boost. Silero VAD, already in sherpa-onnx 2.0.1, finds the speech and ignores noise.
- `POST chatgpt.com/backend-api/transcribe` (the Codex and ChatGPT dictation route) works with the ChatGPT sign-in Still has. On the same whispered clips it scored 6–9% WER, in 0.6–1.5 s. Caveats:
  - It's undocumented.
  - It keeps audio for 30 days.
  - It makes up text on silence.
  - It ignores prompt and vocabulary fields.
- Audio to a multimodal model isn't available through the ChatGPT sign-in: the Codex responses endpoint answers `audio_input_unavailable`. The good apps all clean up text only.
- Plan, in phases:
  - On the phone: Silero VAD, fixed gain, whole-clip final transcript.
  - Cloud tier with Parakeet as the fallback.
  - Vocabulary v2 (port of T3 Code's MIT corrector), learned corrections and prompt changes.
  - A small benchmark recorder.
  - Optional later: the Mac tier and sherpa-onnx hotwords.
