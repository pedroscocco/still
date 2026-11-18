---
# still-dd22
title: 'Talk on home: the waves listen, words appear in place of the greeting, tap again to type'
status: completed
type: feature
priority: normal
created_at: 2026-11-18T18:54:37Z
updated_at: 2026-11-18T19:14:30Z
---

Phone report 36b1f8d7-6e58-47a7-8a7b-a86bf638c827 (0.9.1, home).
- [x] Tapping the mic on home starts listening right there instead of opening the composer
- [x] The home waves become the live voice; the greeting is replaced by the words as they're heard; obvious that it's listening
- [x] While listening, the button shows a T; tapping it switches to typing (today's composer with the keyboard open, carrying the words so far)
- [x] Finishing sends to the assistant as today; cancel returns home calmly
- [x] What's new entry crediting the report

## Summary of Changes

**Interaction.** Tap the home pebble and home listens in place. "Getting ready…" (soft, breathing) shows while the model loads; the mic is already recording, so nothing is lost. Then "Listening…", then the words replace the greeting phrase by phrase, each new stretch inking in. A mono hint under them says "Tap the words to send". The water wakes and follows the voice on top of its drift; the listening rings spread from the pebble, which becomes a tonal T.
- **Send: tap the words or the water.** I chose an explicit tap over a pause timeout, because the assistant can open apps and Pedro often pauses mid-thought, and over an extra send control, because home should keep one control. The water and words cover a large, natural target. Sending runs the last phrase, the clean-up pass and the composer's own path (`openByName` → `ask`). "Transcribing… / Tidying up… / Thinking…" breathes in the hint line, then the answer page appears as today.
- **T:** stops listening and opens today's composer with the keyboard and the words so far, shown at once. The last phrase follows, then the usual tidy swap. The composer keeps its mic.
- **Cancel:** Back, or a tap anywhere else on home (clock, empty paper). The words fade back to the greeting, the rings fade and the water settles. Back while home is "Thinking…" also cancels the request.
- Extra: holding the pebble opens the composer to type straight away. TalkBack offers this as "Type instead".

**How words appear live.** Parakeet is offline, so the new `Listen` class cuts audio into phrases at pauses (`Listen.Cutter`, unit-tested). Each phrase is transcribed when it ends, and the phrase in progress is re-guessed every 1.2 s. Running guesses aren't logged to diagnostics.

**Edge cases.**
- No speech model, or a call: the composer opens as before.
- A call starting mid-listen (AudioManager mode listener) cancels.
- No mic permission: asks. If refused, the composer opens with "Talking needs the microphone. You can type instead."
- Leaving home (onPause), any page change, or opening the report form drops everything.
- The dictation pebble recording elsewhere (`DictateService.listening`, a small additive flag): home says so and doesn't open the mic.
- Two minutes sends, as if tapped.
- TalkBack: the pebble is "Talk to the assistant" / "Type instead". The words have a "Send" click action. "Getting ready" / "Listening" are a polite live region, but the words aren't read aloud, so the mic doesn't hear TalkBack.
- Reduced motion: no rings, waves or fades, and the words still update.

**Files.**
- `Listen.java` (new).
- `MainActivity`: home talk section; `openByName` extracted from `submit`; `ask` works with home's hint line as status.
- `Ink.WaterLine` (behaviour only): `listen`/`voice`, and clickable while listening.
- `Dictation`: Recorder exposes samples while recording, plus a debug real-time WAV source; `loaded()`; quiet `transcribe`.
- `ic_type` via `ink-icons.py`.
- DESIGN.md, docs/implementation.md, README, smoke label, What's new entry and screenshot.

**Tested on the emulator** (Still_dd22, port 5556, fake ChatGPT on 18556, real v3 model pushed after its SHA-256 matched). Audio came from a debug-only WAV played in real time (`files/home-listen.wav`, from macOS `say`), not the host mic: I didn't want to play sound into the room.
- Getting ready → Listening → words phrase by phrase, with waves and rings.
- Send: cleaned prompt reached the fake server, answer page shown.
- T: composer with keyboard and words, then the tidy swap.
- Back, tap elsewhere and leaving to another app all cancel.
- Mic permission denied → composer with the note. Granted with the real (silent) host mic → "Listening…", then sending nothing → "Didn't catch anything" → greeting.
- Reduced motion; dark theme.

**Not tested:**
- Real speech on a phone, including VAD thresholds on the Pixel 9a mic and how lively the waves are with a real voice.
- A real phone call.
- Conflict with the dictation pebble.
- TalkBack on device.
- Load time on the Pixel (about 2.6–6 s on the emulator).
