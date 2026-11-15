---
# still-db33
title: 'Better dictation: LLM clean-up pass after transcription'
status: completed
type: feature
priority: normal
created_at: 2026-11-15T20:24:38Z
updated_at: 2026-11-15T20:39:04Z
---

Pedro: like Wispr Flow — after on-device transcription, an LLM pass fixes words that don't make sense. Research how T3 Code (open source), Wispr Flow, Superwhisper, OpenWhispr do it.

## Checklist

- [x] Research post-transcription clean-up (docs/notes/2026-11-15-dictation-research.md)
- [x] Reusable clean-up API (`Cleanup` / `Dictation.cleanUp`) with 3 s budget and raw fallback
- [x] Use it in the assistant composer and the report dialog (raw first, then swap)
- [x] Settings: toggle (default on) and custom vocabulary
- [x] Diagnostics events (no transcript content)
- [x] Fake stream + smoke test, What's new entry, docs

## Summary of Changes

- Research notes in `docs/notes/2026-11-15-dictation-research.md` (T3 Code, OpenWhispr, Handy, VoiceInk, Whispering, Wispr Flow, Superwhisper).
- New `Cleanup` class (and the `Dictation.cleanUp` facade) is a reusable clean-up pass. It calls the ChatGPT Codex endpoint with `gpt-6-luna` at low effort and no tools. The prompt is strict: the speaker never addresses the model, keep the language, output only the text. It sends the vocabulary from Settings and up to 1,000 characters of field context. The budget is 3 s, falling back to the raw text when off, signed out, on an error or timeout, or when the output looks like an answer. `Cleanup.replace` swaps the cleaned text in only if the raw text is still untouched.
- The assistant composer and the report note both show the raw text immediately, then "Tidying up…", then swap in the cleaned text with a fade and "Tidied up.".
- Settings › Dictation has a "Tidy up with ChatGPT" toggle (default on) and a vocabulary field.
- Diagnostics record `dictation_cleanup` with the outcome, duration and character counts, never the text.
- The fake stream handles clean-up (applied, slow, "answer"). A debug `debugDictation` hook was added. The smoke test checks all three cases, and `FAKE_PORT` is configurable.
- Added a What's new entry for 0.7.0. Updated the README and docs.
