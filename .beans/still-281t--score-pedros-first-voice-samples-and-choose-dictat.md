---
# still-281t
title: Score Pedro's first voice samples and choose dictation defaults
status: todo
type: task
created_at: 2026-11-21T16:43:07Z
updated_at: 2026-11-21T16:43:07Z
parent: still-k0w6
---

Follow-up to Voice sample recorder and Mac benchmark (still-e8oy). Once Pedro has recorded 20-30 samples (Settings › Dictation › Record voice samples, release 0.10.0), in ~/code/still:

- [ ] node scripts/voice-bench.mjs setup (once: venv + ~670 MB pinned models in .local/voice-bench)
- [ ] node scripts/inspect.mjs samples; node scripts/voice-bench.mjs --detail (a/b/d, no uploads)
- [ ] With Pedro's OK (uploads his audio to OpenAI, kept 30 days): --cloud --cleanup
- [ ] Decide: Better transcription on by default? clean-up on? Silero threshold / gain tuning (Speech.THRESHOLD, Conditioning)
- [ ] Not built yet: the 'two hearings' clean-up variant (task 8) isn't in the bench
