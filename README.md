# Still

**A quiet Android home screen with a one-shot assistant that runs on the phone.**

Still shows the time, the weather and today's habits, and has one button: the assistant. Say or type one thing, and it either opens the right app with everything filled in or gives one short answer. Then it gets out of the way.

<p align="center">
  <img src="docs/images/home.jpg" width="150" alt="Home: the time, date, weather, three habit lines and the line of water above the greeting">
  <img src="docs/images/answer.jpg" width="150" alt="The assistant's one short answer, with Continue in ChatGPT and Done">
  <img src="docs/images/voice-keyboard.jpg" width="150" alt="Still's voice keyboard writing dictated words into a text field">
  <img src="docs/images/habits.jpg" width="150" alt="The Habits page: today's habits and the last five weeks">
  <img src="docs/images/blocks.jpg" width="150" alt="A blocked app's screen: it opens for the day once these habits are done">
</p>

Version **0.11.0**. A personal project by one person, for one phone. Android 13 or later.

## What it does

**Home.** The time, the date, the weather (Open-Meteo, approximate location), today's habits and a greeting. A line of still water drifts along the bottom and ripples when touched. Tap the wave button and speak; hold it to type. Swipe up for up to eight shortcuts you choose. Long-press anywhere else for Settings. One cobalt ink on pale paper, inverted at night. See [DESIGN.md](DESIGN.md).

**The assistant.** One prompt, one turn, no chat history. Sign in with your ChatGPT account on the phone; requests go straight to ChatGPT (`gpt-6.1-terra`, low reasoning). The model can only use a small set of validated actions:

- open an app or a link (directions in Maps, a search in Spotify or YouTube),
- hand a drafted message to an app,
- set a timer or an alarm in the clock app,
- add a calendar event for you to save.

Nothing is sent, booked or bought on its own. Otherwise you get one short answer and **Continue in ChatGPT**. Typing an app's name opens it instantly, offline, without the model.

**Dictation.** Speech is transcribed on the phone by NVIDIA Parakeet TDT 0.6B v3 (25 European languages, a one-time ~670 MB download), with Silero VAD so whispers count too. Two optional extras:

- **Better transcription** (off by default) sends speech to ChatGPT's transcription with your sign-in instead, and falls back to the phone's model when offline or slow. OpenAI keeps that audio for 30 days.
- **Tidy up with ChatGPT** fixes misheard words, punctuation and "no wait, I mean" corrections, using a vocabulary list you edit. If it takes more than three seconds, you keep the raw text.

**Voice keyboard.** Still voice is a keyboard you switch to in any app: tap the wave, speak, and the words go where you're typing. T brings your own keyboard back. It needs no accessibility permission and never listens in password or PIN boxes. An older option, **Dictate in any app**, uses the accessibility service instead.

**Habits.** Daily habits ticked by hand or counted for you: steps, workouts and meditation from Health Connect, time in an app, minutes of Still's focus timer, or (with the Mac companion) GitHub commits and a number from your own script. The Habits page shows the last five weeks and your screen time this week. There's a home-screen widget for other launchers.

**Blocks.** Apps, and websites in supported browsers, that stay locked until chosen habits are done: open for the rest of the day, or a few minutes per habit. A block can apply only at certain hours, places or with a Bluetooth device connected, and an NFC tag can count as one more habit. A commitment lock keeps a block from getting looser until a date you pick. Apps opened from Still are always checked; apps opened elsewhere (notifications, recents, links) are caught only with Still's accessibility switch on.

**What's new.** After an update, home shows a short card for each change, and quotes your own report when a change fixes it.

**Experiments.** Settings › Experiments holds ideas being tried, each behind its own switch and off by default. Off is exactly the app without it. Today: **Hermes from home** (send the assistant's prompts to a Hermes agent on your Mac), **Catch-up** (one line on home saying whether a notification needs you, and a page that sorts what's waiting; it never silences anything) and **Blocks without accessibility**.

**Mac companion (optional).** A small Node service on your Mac, reached over Tailscale. It gives signed updates that install while Still is out of view, the Mac-counted habits, crash and error diagnostics, a log of assistant requests (kept only on the Mac), and shake-to-report with an annotated screenshot and a note. The assistant works without it.

### Limits

- The ChatGPT endpoint is the one the Codex CLI uses. It's undocumented and may change or stop working.
- Android 13+ only. Health Connect habits need Android 14+. English UI only.
- The assistant has no memory between prompts and no access to your accounts or services.
- No device-owner enforcement or custom lock screen. Uninstalling Still, clearing its storage or turning off its accessibility switch gets around blocks.
- Website blocking was tried only in Chrome; other browsers are supported from their source and may break.
- Diagnostics cover Still only, and shake-to-report works only while Still is open.

## Install and status

This is a personal project, not a product. Builds are sideloaded and self-signed with `scripts/release.py`. A Google Play internal-test build is being prepared; see [docs/play](docs/play/README.md). Privacy policy: <https://pedroscocco.github.io/still-privacy/>.

## Quick start

See **[setup and updates](docs/setup.md)** for the full install, pairing, service and signing workflow.

Build a personal signed release (Java 17 and Android SDK 36):

```sh
python3 scripts/release.py
```

Install `.local/releases/still.apk` on your phone. Long-press the home screen for Settings, then choose **Sign in with ChatGPT** and **Make Still your home**. Optionally download the speech model.

The Mac companion is optional (Node 22+, Tailscale):

```sh
node scripts/setup.mjs
node backend/server.mjs
# In another terminal, on the Mac:
tailscale serve --bg --https=8444 http://127.0.0.1:9137
```

Then pair the phone in Settings with the HTTPS address from Tailscale and the token in `.local/token`.

## Development

The app is Java with native Android views. Its only third-party runtime library is sherpa-onnx (Apache-2.0) for dictation; Gradle downloads it at a pinned version with a verified checksum. The companion uses Node 22+ built-ins and no packages.

```sh
node --test backend/test/*.test.mjs
./android/gradlew -p android :app:assembleDebug :app:lintDebug
```

The debug app has its own package (`dev.still.launcher.debug`). Only debug builds allow plain HTTP to the emulator host or localhost; release builds require HTTPS.

With a running emulator, `python3 scripts/smoke-android.py` exercises home, settings, instant app launch, a model action, a one-turn answer and refusal of unsafe links. It uses a local fake of the ChatGPT stream, so no quota. The smoke scripts clear the app's data, so use an emulator only. See [validation](docs/validation.md).

## Documents

- [Setup, deployment and OTA updates](docs/setup.md)
- [Current implementation and API](docs/implementation.md)
- [Validation](docs/validation.md)
- [Google Play preparation](docs/play/README.md)
- [Product](PRODUCT.md) and [design](DESIGN.md)
- [Product vision](docs/vision.md)
- [Architecture proposal](docs/architecture.md)
- [Roadmap](docs/roadmap.md)
- [Research and platform constraints](docs/research.md)

No open-source license has been selected. Keep credentials, private content and signing keys out of Git.
