---
# still-1kp2
title: Dictation on the report page hears worse than the voice sample recorder
status: todo
type: bug
created_at: 2026-11-23T08:56:55Z
updated_at: 2026-11-23T08:56:55Z
parent: still-k0w6
---

Report 3a3ff5dc (0.10.3): Pedro dictates on the report page and gets it badly wrong; he then says the same thing in Settings › Dictation › Record voice samples and it comes out perfect. Both ran on the phone's model (Better transcription off), Silero, gain 8x. Find whether the two paths differ (audio source/settings, conditioning, live vs final text, which text ends up in the field) or whether it's just the rehearsed second take.

- [ ] Run the same audio through both paths and compare
- [ ] Fix any difference that makes the report/composer/home path worse
- [ ] Report findings
