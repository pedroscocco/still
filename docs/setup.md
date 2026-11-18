# Setup and updates

## Requirements

- Android 13 or later, with Tailscale connected to the same tailnet as the Mac.
- macOS with Node 22+, Codex CLI, and Tailscale. The runner is tested with Codex CLI 0.166.0; it uses `--ignore-user-config` and `--ignore-rules`, so older CLIs may need upgrading.
- Codex authenticated on the Mac (`codex login`). Queries consume that account's usage. No API key is embedded in the phone.
- For Android builds: Java 17 and Android SDK platform 36. Set `ANDROID_HOME` or `android/local.properties` if necessary. The checked-in Gradle wrapper downloads the build tools.

## Companion

Clone the repo to a durable directory on the Mac, such as `~/code/still`. Run from the repository root:

```sh
node scripts/setup.mjs
codex login
node backend/server.mjs
```

Setup creates a random 256-bit bearer token in `.local/token`, readable only by the current user. It never prints the value. Read that file privately and paste its contents into the phone's connection settings. Do not commit or send the token in chat, URLs, or bug reports.

The companion binds only to `127.0.0.1:9137`. It does not listen directly on the LAN.

```sh
tailscale serve --bg --https=8444 http://127.0.0.1:9137
```

Use the exact HTTPS address printed by Tailscale, including the port, without a path. This is tailnet-only Serve, not public Funnel. Restrict access using your tailnet policies as needed. Choose a different unused HTTPS port if 8444 is already occupied. Existing Tailscale services on other ports are unaffected.

For automatic startup at user login:

```sh
python3 scripts/install-service.py
```

This installs `~/Library/LaunchAgents/dev.still.companion.plist`, with logs under `.local/`. It points to the current checkout; keep that directory in place. The Mac must be awake and the user logged in. A LaunchAgent does not run before user login.

**Habits counted on the Mac.** A "GitHub commits" habit needs the companion signed in to GitHub once: run `gh auth login` on the Mac (the service finds `gh` in `/opt/homebrew/bin`), or put a token with `repo` read access in `.local/github-token` (mode 600; it takes precedence). Restarting the service after installing a new version is enough; there is nothing else to set up. A "number from a script" habit shows its own curl line on the phone. From a script on the Mac you can also use `http://127.0.0.1:9137/v1/habits/value` with the same line. See [Companion habits](implementation.md#companion-habits).

Stop/remove the service:

```sh
launchctl bootout gui/$(id -u)/dev.still.companion
rm ~/Library/LaunchAgents/dev.still.companion.plist
tailscale serve --https=8444 off
```

Do not use `tailscale serve reset`, which would affect unrelated services.

## Build and install

```sh
python3 scripts/release.py
```

On the first build, this generates a private signing key and random password under `.local/`. Subsequent builds reuse them. It builds a signed release and publishes `.local/releases/still.apk` plus `latest.json` for the companion.

**Back up `.local/still.jks` and `.local/signing-password` privately.** Losing the key prevents updating an existing installation with a newly generated key. Neither file belongs in Git.

Transfer the APK to the phone and open it to install, or use `adb install -r .local/releases/still.apk` with a connected device. Android may ask you to allow installs from the app you used to open the APK.

Long-press anywhere on Still's home screen to open Settings:

1. **Sign in with ChatGPT.** The browser opens OpenAI's sign-in page. When it says you're signed in, press Home (or tap Open Still). Requests then use your ChatGPT plan and its limits.
2. Optionally set your name and an "About you" note (preferred apps, how you get around, what you like to read). They're sent with each request.
3. **Download speech model** (about 670 MB, once; Wi-Fi recommended) to enable the talk button.
4. **Make Still your home** and accept Android's Home selection dialog.
5. For development: enter the Tailscale HTTPS address and pairing token, then save and test the connection. That enables updates, diagnostics, and reports.

Tap the sound-wave button to open the assistant. Settings → All apps lists every app, and Android Settings stays reachable from Still's Settings, including for switching back to your previous Home app.

## OTA app updates

This is APK updating, not an Android OS OTA system.

1. Increment `versionCode` and `versionName` in `android/app/build.gradle`.
2. Run `python3 scripts/release.py` on the companion Mac using the original signing key.
3. That's it. From 0.3.0, Still checks the companion when it opens (at most every 15 minutes, and right after an update), downloads and verifies a new release in the background, and installs it without a prompt the next time Still is out of view, for example when you open another app or the screen turns off. Still restarts on the new version; settings, sign-in, the speech model, and queued reports are kept.

Settings → Check for update still installs immediately. Allow Still as an installation source if Android asks, then check again.

Silent installs use Android 12+'s self-update permission (`UPDATE_PACKAGES_WITHOUT_USER_ACTION`). If Android still requires approval, Still retries once a minute later (Android holds off back-to-back silent updates for about 30 seconds). If it's still required, Still asks the next time you open it, then installs with Android's prompt. It never opens an installer over another app.

The app downloads over the authenticated connection, verifies SHA-256 and package/version metadata, and passes the APK to Android's PackageInstaller. Android verifies signing compatibility, so only builds signed with your key can update Still.

The first install must be transferred manually. An installation older than 0.3.0 doesn't have automatic updates: use Check for update and approve once. Publishing during a download can produce a hash mismatch; the next check retries. The update directory serves one current release. This updates the Still app, not Android itself.

## Data and troubleshooting

Diagnostics and reports are stored on the Mac in `.local/observability/`, readable only by your user. Reports deliberately contain screenshots and notes. Toggle the screenshot off before sending if the screen shows something private. Read the queue with `node scripts/inspect.mjs reports new` from the deployed checkout.

Prompts are not stored on the phone. Each one goes to ChatGPT with `store: false`, along with your installed app list, name, and "About you" text; OpenAI's ChatGPT terms apply. ChatGPT and companion tokens are encrypted with Android Keystore, and Android backup/transfer is excluded. Sign out in Settings to delete the ChatGPT tokens from the phone. Dictation audio is processed on the phone and discarded.

Since 0.4.0 the app doesn't use the companion's Codex jobs; the next two paragraphs apply to older versions. The companion retains up to 100 jobs in memory, with completed jobs expiring after an hour on subsequent requests. A restart drops jobs. The client retries with the same request ID to avoid duplicate work while a job is retained. When the companion restarts or a job expires, Retry resubmits it. Only one Codex query runs at once.

Codex uses an ephemeral session, an empty temporary workspace, read-only sandbox, disabled shell/app/browser/computer/multi-agent features, and ignores the user's normal Codex config/rules. This is a chat prototype, not a hardened multi-tenant service. It still runs as your Mac user and uses your Codex authentication; deploy only for trusted personal devices.

- Connection failure: check Tailscale, Mac sleep/login state, service logs, HTTPS address, and token.
- Runner failure: run `codex login status` on the Mac and check that its CLI supports the documented flags.
- Busy: another query is running; retry shortly. Clearing a conversation does not cancel an already running Mac query.
- Lost pairing: re-enter the token. To rotate it, replace `.local/token` with a fresh cryptographically random token, restart the companion, and pair the phone again.
- No update: confirm the release script ran in the same checkout used by the companion.

References: [Codex non-interactive mode](https://learn.chatgpt.com/docs/non-interactive-mode), [Tailscale Serve](https://tailscale.com/docs/reference/tailscale-cli/serve), [Android PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller).
