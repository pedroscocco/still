# Still

**A quiet Android home screen, with an assistant on your Mac.**

Still is a temporary codename for a personal Android environment inspired by the simplicity of Niagara and minimalist phone. The first version focuses on functionality and leaves room to change direction.

## Version 0.1

- Minimal text launcher with app search and long-press favorites.
- Bottom-right action button opens the assistant.
- Simple chat with local conversation history and recoverable request retries.
- A Node.js companion runs queries through the logged-in Codex CLI on your Mac.
- Private HTTPS connection through Tailscale Serve, plus a pairing token protected with Android Keystore.
- Signed APK distribution from the companion, with an in-app update check and Android installation confirmation.

Android 13+ only. No phone-control tools, device-owner restrictions, voice input, or custom lock screen yet. The assistant answers questions; it cannot operate the phone in this version. Codex executes on the Mac, but model inference uses the configured Codex service, not a local model.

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

Install `.local/releases/still.apk` on your phone. In Still → Settings, enter the HTTPS address from Tailscale and the contents of `.local/token`. Test the connection, then choose **Make Still your home**. Long-press an app name to add it to the home screen.

## Development

The Android prototype uses Java and native Android views with no third-party runtime libraries. This keeps the initial build and permission surface small; the earlier Kotlin/Compose proposal remains an option for a later UI rewrite. The backend uses Node 22+ built-ins with no package dependencies.

```sh
node --test backend/test/*.test.mjs
./android/gradlew -p android :app:assembleDebug :app:lintDebug
```

The debug app has a separate package (`dev.still.launcher.debug`). Only debug builds allow plain HTTP to the emulator host `10.0.2.2` or localhost. Release builds require HTTPS.

With a running emulator and local companion, `python3 scripts/smoke-android.py` exercises pairing, a real Codex reply, and persisted history. It uses your Codex account and changes only the debug app's setup. See [validation](docs/validation.md).

## Documents

- [Setup, deployment, and OTA updates](docs/setup.md)
- [Current API and implementation](docs/implementation.md)
- [Validation](docs/validation.md)
- [Product vision](docs/vision.md)
- [Architecture proposal](docs/architecture.md)
- [Roadmap](docs/roadmap.md)
- [Research and platform constraints](docs/research.md)

No open-source license has been selected. Keep credentials, private content, and signing keys out of Git.
