---
# still-1kp2
title: Dictation on the report page hears worse than the voice sample recorder
status: completed
type: bug
priority: normal
created_at: 2026-11-23T08:56:55Z
updated_at: 2026-11-23T09:09:19Z
parent: still-k0w6
---

Report 3a3ff5dc (0.10.3): Pedro dictates on the report page and gets it badly wrong; he then says the same thing in Settings › Dictation › Record voice samples and it comes out perfect. Both ran on the phone's model (Better transcription off), Silero, gain 8x. Find whether the two paths differ (audio source/settings, conditioning, live vs final text, which text ends up in the field) or whether it's just the rehearsed second take.

- [x] Run the same audio through both paths and compare
- [x] Fix any difference that makes the report/composer/home path worse (none found; added a lost-audio measure for the one thing the emulator can't show)
- [x] Report findings

## Findings

**The paths are the same. Nothing in the code makes the report page hear worse.**

Compared side by side (report/home = `Listen`; composer, pebble and the sample draft = `Dictation.transcribe(samples)` via `Vad.trim`):

| | Report / home (`Listen`) | Sample page draft, composer, pebble |
|---|---|---|
| Microphone | `Dictation.Recorder`, `VOICE_RECOGNITION`, 16 kHz mono 16-bit, same buffer | same class, same settings |
| Noise suppression / AGC | none added by Still (only what the `VOICE_RECOGNITION` source does) | same |
| Silero | one instance per recording, scored window by window on a copy boosted by the gain so far | same scorer, same order |
| Kept speech | `Vad.Tracker` as the audio arrives, recorder forgetting what's done | `Vad.Tracker` over the whole recording |
| Gain / chunks | `Dictation.transcribe(clip)`: one fixed gain, ≤30 s chunks | same method |
| Tier | `Transcribe.transcribe` (off → device) | `Transcribe.recording` (composer, pebble); sample draft always device |
| What lands | `landWords` always replaces the live preview with the final text (the note is locked meanwhile) | the final text is inserted |
| Vocabulary / clean-up | vocabulary pass, then clean-up if on and signed in | composer: same; the sample draft has neither |

Evidence:
- `DictationParityTest` streams 60 random whispery recordings through Listen's loop (random step timing, phrases waiting while the model "loads", the recorder forgetting) and through `Vad.track` on the whole recording: the kept clip, pauses, speech seconds and gain are identical sample for sample (a quarter-second of over-forgetting makes it fail, so it's sensitive).
- On the emulator with the real Parakeet model, one of Pedro's real quiet samples (16.4 s, from 0.10.2) went through the report page (`debugReportTranscribe`), the sample page (`voice-sample.wav` as the microphone) and the composer (`debugTranscribe`): all three gave **byte-identical text** (161 chars) from 16.3 s kept, 14.3 s speech, gain 8.0x.
- No clean-up ran in that session (no `dictation_cleanup` events), so the report's words were the raw transcript plus the vocabulary pass.
- The session's diagnostics show the report takes held little speech for their length: 23.2 s of audio with 4.1 s of speech (peak 0.062), 35.6 s with 9.1 s (old-gate voice 0.2 s, peak 0.051), against the sample takes' 10.5 s with 4.0 s and 31.6 s with 18.7 s. Characters per second of speech were normal in both (65 chars for 4.1 s), so Silero wasn't throwing speech away in one path only; the report takes were mostly quiet with soft, short bursts.

**Most likely explanation:** the sample was a rehearsed second take, said more deliberately, often louder and closer to the microphone. The first take on the report page was spontaneous, very quiet (peaks 0.05–0.06) and broken up.

**One thing the emulator can't show:** on the phone, live previews run Parakeet while the report records. If that ever starved the recorder thread, Android would drop audio (an overrun) and words would vanish from the report path only. The session's timestamps don't suggest it: the recordings' lengths match the time between opening the report and the final text. To settle it on the next report, `<name>_heard` and `voice_sample_recorded` now log `lost X s`, the microphone's running time minus the audio read (a little start-up latency is normal; seconds would mean overruns).

The feature in still-kft9 (hold the stop button to save the take as a sample) will capture real report-page takes with their surface and tier, so the benchmark can compare them with rehearsed samples directly.

## Summary of Changes

- No pipeline fix needed: all dictation paths already share the same recorder, Silero, gain, whole-clip decode and tier.
- `DictationParityTest` (new): live listening keeps exactly what the whole-recording path keeps.
- `Dictation.Recorder.lostSeconds()`; `<name>_heard` and `voice_sample_recorded` log `lost X s`.
