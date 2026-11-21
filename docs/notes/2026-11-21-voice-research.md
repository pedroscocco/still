# Much better voice input: research and plan (2026-11-21)

Research for the epic "Much better voice input: transcription and cleanup". It follows [the clean-up research](2026-11-15-dictation-research.md).

## Summary

- **The main problem is Still's own front end, not Parakeet.** Two things discard whispered speech before the model hears it. The energy gate is `Speech.VOICE` = 0.035, which is about −44 dBFS RMS per 100 ms chunk, not −29 as first suspected. The phrase cutter in `Listen` drops audio below that level between phrases. On Pedro's phone, recent report and home listens of 16–38 s kept only 1.4–5.6 s as "voice", with the loudest chunk at 0.09–0.14. They produced 0.6–3.7 characters per second of audio. A whole-clip composer dictation produced about 11, and fluent speech is about 14. In a replay on the Mac with the same model and code paths, the cutter lost a whole sentence of quiet whispered speech, doubling the word error rate (WER) from 22% to 47%. Fed the whole clip, Parakeet transcribed it. Two levels quieter, the gate returned "Didn't catch anything" for speech Parakeet transcribes fine after a gain boost.
- **Fix 1 (on the phone, no privacy change):** replace the level gate with Silero VAD and add a fixed gain boost. Silero is already inside the sherpa-onnx 2.0.1 library Still ships; it only needs a 0.6 MB model file. The gain boost is VocaPhone's idea: one fixed gain of up to 8× per recording, never AGC. Then transcribe the whole recording at the end instead of stitching phrases together. In tests, Silero found 12–13 s of speech in a 13.7 s whispered clip that the level gate scored as 0–3 s, and it found nothing in noise.
- **Fix 2 (the big quality jump):** use the transcription endpoint ChatGPT and Codex use, `POST https://chatgpt.com/backend-api/transcribe`, with the ChatGPT sign-in Still already has. No new account is needed. The open-source Codex client calls it (`codex-rs/backend-client/src/client.rs`, `transcribe_audio`). Tested from the Mac with Pedro's Codex sign-in on synthetic clips, it gave 6–9% WER on whispered speech where on-device Parakeet gave 22–47%. It took 0.6–1.4 s for 6–14 s clips and 2.4 s for 110 s of AAC. It accepts WAV, M4A/AAC and Ogg/Opus. It ignores `prompt`, `model` and `language`, so vocabulary has to be handled elsewhere. **It keeps the audio as a ChatGPT file asset for 30 days** (`asset_ttl: "30d"`) and it **makes up text on silence**: on near-silent noise it returned the account holder's full name. Gate the audio with the VAD before upload, and make it an explicit setting.
- **The good apps send audio only to their speech-to-text model; clean-up takes text.** That's true of Wispr Flow (cloud speech model, then a fine-tuned Llama on text), Superwhisper (voice model, then a language model in each mode), T3 Code (local or cloud speech-to-text, then a text-only clean-up) and Handy, VoiceInk and OpenWhispr. None of them sends audio to a multimodal model for clean-up. Through the ChatGPT sign-in it isn't possible anyway: the Codex responses endpoint answers `audio_input_unavailable` for both gpt-6-luna and gpt-6.1-terra. So clean-up stays text-only, but gets a better transcript, a structured vocabulary with "sounds like" aliases and a deterministic correction pass, and learned corrections.
- **Recommended architecture.** VAD, then gain. Parakeet keeps showing words live on the phone. When you stop, the whole clip goes to cloud transcription (if switched on and signed in), with on-device Parakeet on the whole clip as the fallback. Then vocabulary correction, then the optional clean-up. A Mac companion model isn't worth building now, because the cloud endpoint is better and needs nothing new. It stays the option if audio must not go to OpenAI.
- **Benchmark: a small one, after the quick wins.** The quick wins are clear without one. Choosing the defaults (cloud versus on-device, clean-up on or off) and tuning the VAD need 20–30 of Pedro's real recordings with typed references. A Wispr Flow comparison isn't needed.

## What Pedro's phone shows

Read-only, from `node scripts/inspect.mjs events` and `.local/observability/events.json` in `~/code/still` (2026-11-12 to 2026-11-21). The `voice`/`peak` fields only exist since 0.9.x.

| When | What | Audio | Characters | Voice (≥0.035) | Loudest chunk | Characters per s of audio |
| --- | --- | --- | --- | --- | --- | --- |
| 11-20 12:57 | dictate anywhere (whole clip) | 19.7 s | 216 | n/a | n/a | 11.0 |
| 11-21 09:44 | report listen | 52.4 s | 194 | 11.5 s | 0.607 | 3.7 |
| 11-21 09:45 | report listen | 33.4 s | 103 | 4.8 s | 0.171 | 3.1 |
| 11-21 11:03 | home listen | 23.9 s | 44 | 1.8 s | 0.091 | 1.8 |
| 11-21 14:55 | report listen | 37.7 s | 72 | 5.6 s | 0.143 | 1.9 |
| 11-21 14:56 | report listen | 15.9 s | 10 | 1.4 s | 0.127 | 0.6 |
| 11-21 14:56 | report listen | 16.5 s | 40 | 2.1 s | 0.132 | 2.4 |

Also: eleven home listens on 11-20 of 1–8 s returned 0–5 characters, and one at 09:11 on 11-21 had 0.3 s of voice in 6.6 s. The one listen with a normal-voice peak (0.607) got far more voice. Pauses to think explain some of the gap, but not a 15.9 s report that came back as 10 characters.

**The level scale.** `Speech.level` is RMS × 32768 / 6000, so 1.0 is about −15 dBFS and the 0.035 gate is about −44 dBFS RMS (the code comment is right). Pedro's *loudest* 100 ms chunks are at −36 to −30 dBFS, so most chunks of whispered speech sit below the gate. The Android CDD sets `VOICE_RECOGNITION` up for this: AGC and noise reduction **must** be off by default, and the source *should* be calibrated so 90 dB SPL gives an RMS of 2500, about −22 dBFS ([CDD 5.4](https://android.googlesource.com/platform/compatibility/cdd/+/refs/tags/android-mainline-12.0.0_r98/5_multimedia/5_4_audio-recording.md)). Conversational speech at 30 cm is around 60–65 dB SPL, about −52 to −47 dBFS on that scale (closer to the mouth it's louder), and a whisper is 20–30 dB below it. So a level gate tuned for "speech at arm's length" can't see whispers.

## Experiments run for this note

All on the Mac (M4, 16 GB) on 2026-11-21. Scripts and clips are in this session's scratchpad, not in Git.

**Clips.** Synthetic speech from macOS `say`: a normal voice, and the `Whisper` voice as a stand-in for whispering. The whispered clip is three sentences with 1.3 s pauses ("Can you move my dentist appointment to Thursday afternoon. Then text Marta that I will be a little late tonight. And remind me to water the plants before I leave for Porto."). Versions `pq8`/`pq14`/`pq20`/`pq26` are attenuated by 8–26 dB with a quiet pink-noise floor. `pq8`'s loudest chunk (0.143) matches Pedro's report listens. TTS whisper is only a proxy for a real whisper, so the trends hold but the numbers won't transfer exactly.

**On-device path.** Python sherpa-onnx 2.0.2 with the same pinned Parakeet TDT 0.6B v3 int8 files (same SHA-256) and a line-for-line port of `Speech.in` and `Listen.Cutter`.

| Clip | Whole clip (composer path) | Phrase cutter (home and report) | Gain ≤8× then whole clip | Cloud `/backend-api/transcribe` |
| --- | --- | --- | --- | --- |
| `pq8` (Pedro's level) | 22% WER | **47%**: first sentence gone | 22% | **9%** |
| `pq14` | 28% | 44%: words lost at both ends | 25% | **6%** |
| `pq20` | **"Didn't catch anything"** (gate) | nothing | 25% | not run |
| `pq26` | **"Didn't catch anything"** (gate) | nothing | 25% | **9%** |
| noise only (5 s) | gated | gated | empty | **"<account holder's full name>."** |

Notes:

- Parakeet copes with quiet audio. Gain changed its WER little, because its features normalise level. What gain fixes is Still's own gates. Parakeet's errors on whispers are mishearings ("Sentex are enough" for "Then text Marta", "blast" for "plants", "Portal" for "Porto"), and clean-up can't reliably undo those.
- The cloud model heard nearly everything, on the same clips and at every level. Its one miss was the first words ("Review" for "Can you move").
- Silero VAD (sherpa-onnx `VoiceActivityDetector`, threshold 0.3, as in T3 Code) found 12.4–13.1 s of speech in each 13.7 s whispered clip down to `pq20`, 7.1 s at `pq26` raw and 13.0 s after gain. On 5 s of pink or brown noise, raw or boosted, it found nothing. Where the level gate saw 0–3 s, Silero separates speech from quiet.
- The cloud endpoint returned text for near-silent noise: the full name on the ChatGPT account. It hallucinates on silence, and it seems to use account context (the name, perhaps more) as a hint. Never upload a clip the VAD says is empty.
- The endpoint ignored the form fields `prompt`, `model`, `language` and an invalid model name: no error and no visible effect. Results vary slightly from run to run.
- Latency, from the Mac over home Wi-Fi: 0.5–1.4 s for 5–14 s WAV clips; 3.0 s for a 110 s WAV (3.5 MB), 2.3–2.5 s for the same as 32 kbps AAC/M4A (10× smaller) or 24 kbps Opus/Ogg. An Ogg sent with a WAV MIME type fails with a 500 error.
- The Codex responses endpoint rejected audio input (`input_audio`): "Audio input is not available" (`audio_input_unavailable`) for gpt-6-luna and gpt-6.1-terra. As an `input_file`, `audio/wav` isn't an accepted MIME type.

## Findings by app

### T3 Code (open source, MIT; `pingdotgg/t3code` at `27125d7`)

- **Two routes on mobile** (`apps/mobile/src/features/voice-input/VoiceInputProvider.tsx`):
  - **"Local" on Android** is Google **ML Kit GenAI Speech Recognition** (`com.google.mlkit:genai-speech-recognition:1.0.0-alpha2`, `GoogleVoiceTranscriber.kt`). It tries `MODE_ADVANCED` (Gemini Nano through AICore), then `MODE_BASIC`. Google's docs list Advanced mode for **Pixel 10 only**, so a Pixel 9a would get Basic, the older on-device model ([ML Kit GenAI speech](https://developers.google.com/ml-kit/genai/speech-recognition/android)).
  - **"Environment"** records the whole clip and uploads 16 kHz PCM to the user's own T3 server (`environmentTranscriber.ts`).
- **Capture.** `AudioRecord`, `VOICE_RECOGNITION`, 16 kHz mono 16-bit (`LiveVoiceRecorder.kt`). No AGC, no NoiseSuppressor, no gain, like Still today.
- **Server speech-to-text** (`apps/server/src/speech/`). There are local GGUF models through `transcribe-cpp` (the Handy model catalogue: Parakeet Unified EN 0.6B and Nemotron Streaming 3.5 recommended), or cloud with the user's own API key. The cloud options are OpenAI `gpt-transcribe` with `keywords[]` and `languages[]`, xAI `grok-voice-transcribe-2.0` with `keyterm`, or OpenRouter (`CloudSpeech.ts`). The catalogue's own English error rates: Parakeet TDT v3 4.8%, Parakeet Unified 4.0%, Whisper large-v3-turbo 4.4% but about 10× slower on CPU.
- **VAD.** **Silero VAD v6.2** on 32 ms frames (`audio.ts`): onset when the probability is over 0.3 for 60 ms, 450 ms kept before onset, 450 ms after speech ends, and long clips cut at the best pause near 30 s (hysteresis 0.5/0.35). "Silence filtering" is a setting, on by default. With it off, nothing is gated. If the VAD fails, the raw audio is kept.
- **Vocabulary.** `customWords.ts`: up to 100 terms, each with up to 8 aliases ("sounds like" spellings), plus up to 8 automatic "hints" from context. The terms go to the speech model where it supports vocabulary, or to the cloud as keywords. Afterwards a **deterministic corrector** runs: exact aliases, then fuzzy matching over 1–4-word windows using edit distance and Soundex, threshold 0.18, keeping the original's case and any possessive. It also runs after the LLM.
- **Clean-up.** Text-only, through the text-generation model the user picked. The prompt is in `packages/contracts/src/speech.ts` (see [the earlier note](2026-11-15-dictation-research.md)). It can also strip filler words deterministically (`fillerWords.ts`), with an optional spoken "correction cue".

### Codex and ChatGPT (OpenAI)

- **Codex Desktop dictation records the whole clip** and posts it as a multipart `file` to `https://chatgpt.com/backend-api/transcribe` with the ChatGPT access token and `ChatGPT-Account-Id` ([openai/codex#20668](https://github.com/openai/codex/issues/20668); `codex-rs/backend-client/src/client.rs`, `transcribe_audio`, which accepts wav, mp3, m4a, webm and ogg and returns `{text}`). With an API key it gets a 401, so it is tied to a ChatGPT sign-in like the one Still uses. The model behind it isn't documented. A community proxy substitutes `gpt-4o-mini-transcribe`, and OpenAI's public API now recommends `gpt-transcribe` ([OpenAI speech-to-text](https://developers.openai.com/api/docs/guides/speech-to-text)). *Guess:* the ChatGPT apps' own dictation uses the same route.
- Codex's realtime voice session uses `gpt-4o-mini-transcribe` for input transcription, with `noise_reduction: near_field` and server VAD (`codex-api/src/endpoint/realtime_websocket/`). That's a streaming option for later, not tested with a ChatGPT sign-in.

### Wispr Flow

- Speech-to-text is **always in the cloud** ([data controls](https://wisprflow.ai/data-controls)). Their own models have been layered on speech recognition since before Whisper. The newest is **Canto** (September 2026), whose evaluation set explicitly includes low recording volume and **whispered and far-field speech**, trained with supervised fine-tuning and reinforcement learning ([Canto](https://wisprflow.ai/canto)). **Whisper mode** is a settings toggle (beta since 2024). The CTO says no ASR system has been trained for whispered speech and that even labelling it is hard ([technical challenges](https://wisprflow.ai/post/technical-challenges); [changelog](https://roadmap.wisprflow.ai/changelog/ocean-use-flow-everywhere-with-whispering-mode-in-beta)).
- Clean-up is a fine-tuned Llama on the text. The budget is under 700 ms in total: about 200 ms each for speech-to-text, the LLM and the network. Context comes from the active app and your history, and edits teach it your style ([earlier note](2026-11-15-dictation-research.md)). On Android it's an accessibility service plus a bubble, as in Still. A personal dictionary arrived on Android in March 2026 and "prioritizes those words during transcription", so it biases the speech model, not just the LLM ([Android](https://wisprflow.ai/android), [what's new](https://wisprflow.ai/whats-new/march-2026)). *Guess:* whisper mode means a gain and VAD setup for low levels plus their whisper-trained model. It isn't documented.

### Superwhisper

- A **mode** is a voice model plus optional AI processing with a prompt. Each mode picks its own voice model, local or cloud, and language model ([modes](https://superwhisper.com/docs/modes), [choose your model](https://superwhisper.com/docs/get-started/choose-your-model)). Super Mode adds the app's context and spells names and terms correctly. Vocabulary and text replacements are separate features. Context comes from selected text, the app, and the clipboard, each opt-in. The docs warn that more context can make results worse.

### Claude app

- The help centre says dictation turns speech into text for you to edit, and the recording is deleted after conversion unless you opt in to sharing ([Claude help](https://support.claude.com/en/articles/10065434-using-dictation-on-claude-mobile)). The model and whether it runs on the phone aren't published. *Guess:* cloud, because "we delete your audio" implies it left the phone. No public clean-up step.

### Other open source worth copying

- **VocaPhone** (`VocaHQ/vocaphone`, AGPL-3.0, Android, sherpa-onnx, a bubble like Still's). It is the closest relative, and its licence means **ideas only, no code**.
  - `SpeechAudioConditioning.kt`: **one fixed gain per recording, never AGC** ("AGC pumps, and pumping is worse for a recognizer than a quiet signal"). It removes any DC offset, measures the level as the 98th percentile of 20 ms frame peaks (so a tap on the glass doesn't set it), targets a peak of 0.85, caps the gain at 8×, leaves anything below a 0.005 peak alone as silence, and rounds peaks off with a tanh limiter. The gain applies only to the copy the on-device model sees; the gateway gets raw audio.
  - `PauseDetector.kt`: "quiet" is judged against a tracked noise floor (speech is 4× the floor, never below about −42 dBFS), not a fixed level.
  - `RecognitionHints.kt`: one ordered hint list for every engine: a Whisper prompt, Qwen3-ASR hotwords, and sherpa-onnx hotwords for Parakeet Unified only. TDT beam search in sherpa-onnx "can drop whole sentences".
  - `CorrectionLearner.kt`: diffs the dictated span as inserted against the same span later and learns spelling fixes only ("heard → corrected" pairs, never the text). It suggests a dictionary entry, or adds one after repeats.
  - `tools/asr-bench`: WER on LibriSpeech plus a 50-sentence names-and-jargon set spoken by six `say` voices.
- **FUTO Voice Input** (Android, whisper.cpp): WebRTC VAD. Nothing public on gain ([repo](https://github.com/futo-org/voice-input)).
- **Handy** (MIT) and **VoiceInk** (GPL): Silero VAD plus whole-clip decoding. VoiceInk adds context blocks to clean-up ([earlier note](2026-11-15-dictation-research.md)).
- **sherpa-onnx hotwords for Parakeet.** They exist for NeMo transducers through `modified_beam_search` with a BPE vocabulary ([PR #3077](https://github.com/k2-fsa/sherpa-onnx/pull/3077), [docs](https://k2-fsa.github.io/sherpa/onnx/hotwords/index.html)). But beam search with TDT v3 returns empty or made-up text in about 20% of requests ([#3267](https://github.com/k2-fsa/sherpa-onnx/issues/3267)). The fix for dropped sentences came after 2.0.1 ([jabberwrite#7](https://github.com/marklechtermann/jabberwrite/issues/7)), and VocaPhone uses hotwords only with Parakeet Unified ([VocaHQ PR #459](https://github.com/VocaHQ/vocaphone/pull/459)). Not worth it for Still now.
- **Mac models.** parakeet-mlx is about 0.5 s and mlx-whisper large-v3-turbo about 1.0 s for a short clip on an M4. Parakeet-TDT v3 runs at about 54× real time and turbo at about 14× on an M1 Max ([vllm-mlx audio benchmarks](https://vllm-mlx.is-a.dev/benchmarks/audio/), [MacParakeet write-up](https://macparakeet-website.pages.dev/blog/whisper-to-parakeet-neural-engine)). Whisper takes an initial prompt, which is a cheap way to bias vocabulary.

## Options for Still (no new paid accounts)

| Option | Quality on Pedro's whispers | Latency after stop | Privacy | Effort | Risks |
| --- | --- | --- | --- | --- | --- |
| **A. Front-end fix:** Silero VAD replaces the level gate, fixed gain ≤8×, whole-clip final decode | Recovers the words now lost (47% → ~22% WER in the test); Parakeet's mishearings stay | Same as today; a whole clip of 20–30 s decodes in 1–3 s on the phone | Unchanged: audio stays on the phone | Small to medium (Speech, Listen, Dictation; 0.6 MB model) | Live words change once at the end; long reports need chunking at VAD pauses |
| **B. Cloud speech-to-text via ChatGPT sign-in** (`/backend-api/transcribe`) | Best measured: 6–9% WER on whispers; good punctuation | 0.6–1.5 s for typical clips; about 2.5 s for 2 min of AAC | Audio goes to OpenAI and is kept 30 days as a ChatGPT asset; plan quotas apply | Medium (multipart client, AAC encode, setting, fallback, fake server) | Undocumented; may change or be blocked; makes up text on silence (gate with A); no vocabulary input |
| **C. Audio to a multimodal LLM** (one transcribe-and-clean pass) | n/a | n/a | n/a | n/a | Not possible: the ChatGPT Codex endpoint rejects audio input |
| **D. Mac companion speech-to-text** (whisper.cpp or MLX large-v3-turbo with a vocabulary prompt, or parakeet-mlx) over Tailscale | Likely between A and B; turbo is better than Parakeet on hard audio, and the prompt helps names (not measured) | Upload plus about 0.5–1.5 s on the M4; fails when the Mac sleeps or is off-network | Audio stays on Pedro's devices | Medium to large (Python or C++ sidecar; the companion has no runtime dependencies today) | Mac availability; a second model to maintain |
| **E. Better on-device model** (Parakeet Unified with hotwords; Canary 1B; ML Kit Basic) | Small gains on names; no evidence of better whispers | Similar or slower | On the phone | Medium to large (new downloads, sherpa-onnx upgrade) | TDT beam-search bugs; download size; ML Kit Advanced isn't on the Pixel 9a |
| **F. NoiseSuppressor or AGC effects, or a different audio source** | Probably worse: AGC pumps, and noise suppression adds artefacts the models weren't trained on | n/a | n/a | Small | The CDD keeps them off for ASR on purpose. Keep `VOICE_RECOGNITION` |
| **G. Lower `Speech.VOICE` only** (e.g. 0.012, or relative to a measured noise floor) | Partial: more whispers pass, more noise passes | Same | Same | Tiny | Parakeet makes up words from noise (report b311c0c6). A stopgap until A |

## Recommended architecture

```
mic (VOICE_RECOGNITION, 16 kHz mono, keep the whole clip)
 └─ Silero VAD (sherpa-onnx, 0.3 threshold, 60 ms onset, 450 ms pre/post)  ── no speech → "Didn't catch anything"
     ├─ live: speech segments → fixed gain → Parakeet phrase guesses on screen (home, report)
     └─ on stop: speech-only audio (VAD-trimmed, gaps shortened)
          ├─ tier 1 (Settings › Dictation › "Better transcription", signed in, online):
          │     AAC → POST chatgpt.com/backend-api/transcribe, budget ~2 s + 30 ms per s of audio
          └─ tier 2 (off, signed out, offline, error or slow): fixed gain → Parakeet on the whole clip
               (chunked at VAD pauses ≤ 30 s, as T3 Code does)
 └─ vocabulary pass: aliases plus fuzzy matching (deterministic, offline)
 └─ optional clean-up (gpt-6-luna, text only) → vocabulary pass again → swap in, as today
```

- **Keep the whole recording.** `Listen` drops audio before the current phrase (`Recorder.forget`). At 32 KB/s, two minutes is 3.8 MB and the report's ten minutes is 19 MB, which is fine to hold. Keep it, at least for clips up to the composer's two minutes. For the report, keep the speech segments the VAD marked.
- **Live words stay on the phone.** Home's words-as-you-speak keep coming from Parakeet. On stop, the cloud result replaces them, and the existing "only if the field is still exactly what we put there" rule (`Listen.late`) covers the swap. The "Tidying up…" moment becomes one wait for "transcribing, then tidying".
- **The audio leaves the phone only when Pedro has turned that on.** Today's docs and code comments say audio never leaves the phone; they change with tier 1. Settings explains in one line that audio goes to OpenAI with his ChatGPT account and is kept there for 30 days. Diagnostics record the tier used, latency, characters, the VAD's speech seconds and the gain, never words or audio.
- **Mac tier: not now.** If the cloud route breaks or privacy matters more later, tier 1 can become "the companion when reachable", with whisper.cpp large-v3-turbo and the vocabulary as its prompt, behind the same interface.

## Clean-up design

- **Text only.** No good app sends audio to the clean-up model, and Still can't anyway (C). Clean-up quality comes from the transcript. The cloud transcript already has punctuation and is much closer to what was said, so clean-up does less and is safer. Pedro's with/without comparison should be run on top of tier 1.
- **Vocabulary v2** (copy T3 Code, MIT):
  - Entries: a term plus up to 8 aliases ("Tailscale ← tail scale, tales"). The flat 600-character list gets a list editor. Existing text migrates to terms without aliases.
  - A deterministic pass after speech-to-text and again after clean-up: exact aliases, then fuzzy matching over 1–4-word windows (edit distance with a Soundex boost, threshold 0.18, case and possessives kept). It works even when clean-up is off or fails.
  - The clean-up prompt lists terms *and* aliases ("when you see an alias or something that sounds like it, write the term").
- **Learned corrections** (VocaPhone's idea, written fresh): in fields Still owns (the composer and the report note), compare the dictated span as inserted with the text when it's sent. Spelling-only fixes become "heard → corrected" pairs. After two, offer "Always write *X*?" under the composer, then add it as an alias. Store only the pairs, on the phone. Rewordings are ignored. Dictate anywhere can't see later edits reliably, so it doesn't learn.
- **Context:** keep the text around the cursor for Still's own fields and nothing for other apps (as today). Superwhisper's warning and Wispr's opt-in agree. Contact and app names are an optional later source of vocabulary: app labels are already sent to the assistant.
- **Two hearings (an experiment, behind the benchmark):** when both tiers ran, give clean-up the Parakeet transcript as a second hearing ("prefer the first; use the second only to fix a word the first clearly got wrong"). It's cheap, since Parakeet runs anyway for live words. Keep it only if the benchmark shows a gain.
- **Prompt tweaks:** say the speaker often whispers, so expect misheard words that sound alike. Keep the anti-answer rules and the length guard, and add a guard that drops a cloud transcript that is only the account name or a short sign-off when the VAD measured little speech.

## Benchmark: yes, small, and after the quick wins

The front-end fix and the cloud tier are justified by the evidence above. A benchmark is needed to choose defaults (cloud on by default? clean-up on?), tune VAD thresholds on real whispers, and judge two hearings, learned corrections and prompt changes. TTS whispers aren't real whispers.

The cheap version:

1. **Recorder (debug builds, or a hidden row in Settings › Dictation).** Record with the real `Recorder`, keep the raw 16 kHz WAV, type the reference text, pick a tag (normal, quiet, whisper; hand or desk), and upload to the companion with `POST /v1/voice-samples`. Files go in `.local/voice-samples/` on the Mac and never in Git. 20–30 clips of 3–40 s cover it, in a session of about 15 minutes.
2. **`scripts/voice-bench.mjs` on the Mac:** runs each clip through the variants: today's gate and cutter, VAD plus gain on device (through Python sherpa-onnx with the same model files), cloud, cloud plus clean-up, and two hearings. It reports WER, the hit rate for vocabulary terms and latency, as a table. The scripts written for this note are the starting point.
3. **Wispr Flow:** only if Pedro wants it. Wispr can't take a file, so he'd read the same references into Wispr and paste its output into the sample's sidecar file. Not needed to decide anything above.

## Phased task list

Each task is self-contained. Check every visible change on the emulator, and record any changed animation with check-motion. Use a fake ChatGPT server for anything networked. Run `node --test backend/test/*.test.mjs` and `./android/gradlew -p android :app:assembleDebug :app:lintDebug`.

### Phase 1: quick wins, still on the phone

**1. Silero VAD replaces the level gate.**
- Files: `Speech.java`, `Listen.java`, `Dictation.java`, a new `Vad.java`, tests.
- Silero ships in the sherpa-onnx 2.0.1 AAR (`SileroVadModelConfig`, `Vad`). Bundle `silero_vad.onnx` (643,854 bytes, MIT, SHA-256 `9e2449e1…cbb1fd6`, from the sherpa-onnx `asr-models` release) in assets, or download it with the model and a pinned hash.
- `Speech.in` and `Listen.Cutter` take speech/no-speech from Silero: threshold 0.3, minimum speech 250 ms, minimum silence 500–700 ms for phrase ends, and keep 450 ms before and after.
- Never throw away quiet audio between phrases once speech has started.
- Diagnostics: VAD speech seconds next to the level seconds.
- Risks:
  - Model load time (small).
  - Report b311c0c6's near-silence must still give nothing. Add a test fixture with noise and taps.
  - The level meter animation must not change.
- Validate: unit tests on fixtures (whisper, noise, digital silence, a tap); debug `home-listen.wav` with a quiet whisper on the emulator; on the phone, report listens should show voice seconds close to speaking time.

**2. Fixed gain for the on-device model.**
- Files: a new `Conditioning.java` (pure, tested), used in `Dictation.decode`.
- DC removal; level = 98th percentile of 20 ms frame peaks; gain = min(8, 0.85 / level); nothing below a 0.005 peak; tanh limiter.
- For live phrases, the gain comes from the speech heard so far, and the final pass uses the whole clip.
- Raw audio stays untouched for tier 1.
- Log the gain.
- Risks: amplified noise (capped at 8× and gated by the VAD).
- Validate: unit tests; the bench clips `pq20`/`pq26` must transcribe.

**3. Whole-clip final transcript on home and in the report.**
- Files: `Listen.java`, `Dictation.Recorder`.
- On finish, decode the kept speech segments as one clip, chunked at VAD pauses into pieces of 30 s or less. Don't stitch the phrase texts.
- The live phrase guesses stay as previews.
- Risks: a few seconds of extra decoding for long reports (show "Transcribing…"); memory for ten-minute reports, so keep only the speech segments.
- Validate: an emulator smoke test with a two-sentence quiet WAV; the final text has both sentences.

### Phase 2: cloud transcription through the ChatGPT sign-in

**4. Cloud tier.**
- Files: `ChatGpt.java` (a new `transcribe(Context, byte[] audio, String mime)` reusing `fresh()` and its headers), a new `Transcribe.java` for the tiers, the budget and fallback, AAC encoding (`MediaCodec` plus `MediaMuxer` to M4A, 32 kbps mono; WAV is fine to start), a Settings › Dictation toggle with a one-line privacy explanation, a fake `/backend-api/transcribe` in the debug fake server and `smoke-android.py`, docs (implementation.md Dictation, the Clean-up "never audio" sentence, code comments), and a What's new entry.
- Upload only VAD-confirmed speech. Budget ~2 s + 30 ms per second of audio, then Parakeet.
- Diagnostics: `dictation_cloud` with status, ms, seconds, characters and fallback reason.
- Risks:
  - Undocumented endpoint (as with the assistant).
  - 30-day storage on OpenAI's side.
  - Made-up text on silence: add a guard for "very little VAD speech plus a short transcript", and never upload when there's no speech.
  - Rate limits and 429s fall back silently.
- Validate: unit tests on the multipart body and the fallback rules; the emulator smoke test against the fake; a manual phone test with whispers, signed in and out, in airplane mode.

**5. Home, composer, report and dictate anywhere use the tier.**
- Files: `MainActivity.homeTalkPressed` and friends, `ReportDialog`, `DictateService`.
- The live Parakeet words are replaced on finish under the existing `Listen.late` rules. Dictate anywhere inserts the tier result.
- Risks: a double swap (cloud, then clean-up) must feel like one change. Check the fade with check-motion.
- Validate: a smoke test of each entry point; check-motion on the swap.

### Phase 3: clean-up v2

**6. Vocabulary v2 with deterministic correction.**
- Files: `Cleanup.java` (or a new `Vocabulary.java`), the Settings vocabulary editor, migration of `dictationVocabulary`, tests.
- Port T3 Code's `customWords.ts` (MIT; credit it) to Java: terms and aliases, fuzzy matching over 1–4-word windows with Soundex, run after speech-to-text and after clean-up.
- Risks: over-correcting common words. Use T3's threshold and length rules, and ignore keys shorter than 4 characters.
- Validate: port T3's test cases; the benchmark's vocabulary hit rate.

**7. Learned corrections.**
- Files: the composer and report send paths, a new `Corrections.java` (pairs in prefs), and the offer under the composer.
- Diff the inserted dictated span with the sent text. Spelling-only changes, after two repeats, become an offer to add an alias.
- Risks: privacy (store pairs only, on the phone) and noisy suggestions (allow dismissing them).
- Validate: unit tests on the diff; an emulator check of the offer.
- *Delivered for 0.10.1* (composer and report note; see [implementation](../implementation.md#dictation), Learned corrections).

**8. Clean-up prompt and two hearings.**
- Files: `Cleanup.instructions`/`input`.
- Add the whisper and mishearing note and the aliases. Behind a debug flag, pass the Parakeet transcript as a second hearing.
- Keep only what the benchmark supports.
- Validate: the benchmark plus existing tests.

### Phase 2½ (alongside 4–5): the benchmark

**9. Sample recorder and Mac bench.**
- Files:
  - `ReportDialog` or a debug Settings row (record, type the reference, tag, upload).
  - `backend/` `POST /v1/voice-samples` (authenticated like reports; stored in `.local/voice-samples/`).
  - `scripts/voice-bench.mjs` (plus a small Python helper for sherpa-onnx).
  - Backend tests.
- Risks: private audio, so it's never in Git or diagnostics; the size limit (2 minutes per clip).
- Validate: backend tests; a round trip from the emulator; one bench run on Pedro's first batch.
- *Delivered in 0.10.0* (Settings › Dictation › Record voice samples, `scripts/voice-bench.mjs`; see [implementation](../implementation.md#voice-samples-and-the-benchmark)). The bench run on Pedro's first batch is still to do.

### Later or optional

**10. Mac companion speech-to-text tier** (D), only if the cloud route breaks or Pedro wants audio to stay on his devices. whisper.cpp server with large-v3-turbo and the vocabulary as the initial prompt, behind `Transcribe.java`'s interface.

**11. Parakeet hotwords** (E): wait for a sherpa-onnx release with TDT beam search fixed, or move to Parakeet Unified. Low priority once tier 1 and the vocabulary pass exist.
