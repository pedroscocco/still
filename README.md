# Still

**A quiet Android home screen with a single-turn assistant that runs from the phone.**

Still is a temporary codename for a personal Android environment inspired by the simplicity of Niagara and minimalist phone. It favours doing one thing and getting out of the way.

## Version 0.6

- **Look:** one cobalt ink on pale paper by day, inverted to ink-night when the phone is in dark theme. Type is Recursive (bundled, OFL), icons are hand-drawn ink lines, and a line of still water draws itself in on the home screen, drifts slowly edge to edge while home is in view and ripples when touched. Buttons press into the paper and rings of ink spread from the microphone while you talk; every motion settles back to stillness and the system's Remove animations setting turns it off. See [DESIGN.md](DESIGN.md).
- **Home:** time, date, weather (Open-Meteo, approximate location), and a greeting that changes with the time of day. The only control is the sound-wave assistant button: tap it and speak, and home listens in place (the water moves with your voice, your words replace the greeting; tap them to send, or the T to type instead). Hold it to type straight away, and long-press anywhere else for Settings. Swipe up for **shortcuts**: up to eight apps you pick (Settings › Shortcuts, or hold an app in All apps), drawn in the ink from each app's own monochrome icon; blocks still apply.
- **Assistant:** opens straight to a composer with the keyboard up and a talk button at the bottom. Each prompt is one turn. It either opens an app with everything pre-filled (directions in Maps, a search in Spotify or YouTube, a drafted message, a timer, an alarm, a calendar event) or shows one short answer with **Continue in ChatGPT**. There's no reply box. The talk button becomes send once you type; coming back within 30 seconds of an action offers to try something else or clear it.
- **ChatGPT plan, no backend:** sign in with ChatGPT on the phone. Requests go directly to ChatGPT using `gpt-6.1-terra` with low reasoning, through the same sign-in and endpoint the Codex CLI uses.
- **On-device dictation:** NVIDIA Parakeet TDT 0.6B v3 (int8) through sherpa-onnx. It handles 25 European languages, audio stays on the phone, and the ~670 MB model downloads once. An opt-in setting, **Better transcription** (off by default), sends speech instead to ChatGPT's own transcription with your sign-in (OpenAI keeps the audio for 30 days), falling back to the phone's model when offline, slow or failing; it isn't used by the talk buttons yet. When you're signed in, a quick ChatGPT pass (`gpt-6-luna`) then tidies the text: misheard words and names, punctuation, filler words, and "no wait, I mean" corrections, using a vocabulary list you can edit. It's optional, and you keep the raw text if it takes more than 3 s. **Still's voice keyboard** (Settings › Dictation › Voice keyboard, recommended) dictates into any app: switch to it while typing, tap the wave, speak, and the words go in where you're typing; T brings your own keyboard back. It needs no accessibility permission, so banking apps don't object to it, and it never listens in password boxes. **Dictate in any app** is the older option: a small mic over any app's focused text box, using Android's accessibility permission only for that, never in password fields.
- **App names work offline:** typing an app's name (or "open …") launches it instantly without the model, and matching apps appear as you type. Settings → All apps is the fallback list.
- **What's new:** after an update, the next visit home shows a short card for each new change (a screenshot, a few lines, and your own report quoted with "Fixed" when the change fixes it). Arrows step back through earlier changes; Settings › What's new reopens it.
- **Experiments:** Settings › Experiments holds ideas being tried out, each behind its own switch and off by default; off puts Still back exactly as it was. The first, **Hermes from home**, sends what you say or type to your Hermes agent on the Mac (through the companion) instead of ChatGPT, as text replies. **Catch-up** reads notifications from apps you choose: home says in one line whether anything needs you, and a page sorts what's waiting (by rules, or by ChatGPT if you let it); it never silences or removes anything. See [implementation](docs/implementation.md#experiments).
- **Mac companion** (optional, for development): signed OTA updates that install silently while Still is out of view, habits counted on the Mac (GitHub commits pushed today, or a number your own script sends), crash/error diagnostics, a log of what you ask the assistant (text included, kept only on the Mac) to find requests that took several tries, and shake-to-report with an annotated screenshot and a typed or dictated note.

Android 13+ only. Actions are limited to a small validated set (see [implementation](docs/implementation.md)); Still never sends a message or books anything itself. The ChatGPT endpoint is undocumented and may change or stop working. Diagnostics cover Still only, and shake detection works only while Still is open. No device-owner restrictions or custom lock screen yet.

## Quick start

See **[setup and updates](docs/setup.md)** for the full install, pairing, service, and signing workflow.

```sh
node scripts/setup.mjs
codex login
node backend/server.mjs
# In another terminal, on the Mac:
tailscale serve --bg --https=8444 http://127.0.0.1:9137
```

Build a personal signed release with Java 17 and Android SDK 36 installed:

```sh
python3 scripts/release.py
```

Install `.local/releases/still.apk` on your phone. Long-press the home screen for Settings, then choose **Sign in with ChatGPT** and **Make Still your home**. Optionally download the speech model and pair the Mac companion (HTTPS address from Tailscale plus `.local/token`) for updates and reports.

## Development

The Android app uses Java and native Android views. Its only third-party runtime library is sherpa-onnx (Apache-2.0, with the Kotlin standard library it needs) for dictation. Gradle downloads it at a pinned version with a verified checksum, so it isn't committed. The earlier Kotlin/Compose proposal remains an option for a later UI rewrite. The backend uses Node 22+ built-ins with no package dependencies.

```sh
node --test backend/test/*.test.mjs
./android/gradlew -p android :app:assembleDebug :app:lintDebug
```

The debug app has a separate package (`dev.still.launcher.debug`). Only debug builds allow plain HTTP to the emulator host `10.0.2.2` or localhost. Release builds require HTTPS.

With a running emulator, `python3 scripts/smoke-android.py` exercises the home screen, hidden settings, instant app launch, a model action, a single-turn answer, and refusal of unsafe links. It runs against a local fake of the ChatGPT stream, so it uses no quota. See [validation](docs/validation.md).

## Documents

- [Setup, deployment, and OTA updates](docs/setup.md)
- [Current API and implementation](docs/implementation.md)
- [Validation](docs/validation.md)
- [Product vision](docs/vision.md)
- [Architecture proposal](docs/architecture.md)
- [Roadmap](docs/roadmap.md)
- [Research and platform constraints](docs/research.md)

No open-source license has been selected. Keep credentials, private content, and signing keys out of Git.
