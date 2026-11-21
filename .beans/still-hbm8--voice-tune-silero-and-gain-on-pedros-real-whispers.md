---
# still-hbm8
title: 'Voice: tune Silero and gain on Pedro''s real whispers; faster final decode for long reports'
status: todo
type: task
created_at: 2026-11-21T16:01:19Z
updated_at: 2026-11-21T16:01:19Z
parent: still-k0w6
---

Follow-up to Hear whispers (still-9djg). 1) Check on the phone that report and home listens show Silero speech seconds close to speaking time (diagnostics <name>_heard: speech, kept, voice, gain). Tune Speech.THRESHOLD/MIN_SILENCE and Conditioning.SILENT on real recordings (the benchmark, task 9). Synthetic clips at -52 dBFS peak lost two of three sentences. 2) The whole-clip final decode takes ~5 s for a minute of speech on the emulator, so a 10-minute report could wait tens of seconds after Stop: decode closed ≤30 s chunks in the background while recording (gain from the speech so far, maybe re-decoded if the gain changes a lot). 3) Parakeet dropped one sentence of twelve inside a 16 s chunk in a 78 s report test; consider shorter chunks.
