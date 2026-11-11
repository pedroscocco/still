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

In Still → Settings:

1. Enter the Tailscale HTTPS address and pairing token.
2. Save connection, then test connection.
3. Choose Make Still your home and accept Android's Home selection dialog.

The assistant button is at the bottom right. Long-press app names in Apps to pin/unpin favorites. Android Settings remains accessible from Still Settings, including switching back to your previous Home app.

## OTA app updates

This is APK updating, not an Android OS OTA system.

1. Increment `versionCode` and `versionName` in `android/app/build.gradle`.
2. Run `python3 scripts/release.py` on the companion Mac using the original signing key.
3. On the phone, choose Settings → Check for update.
4. Allow Still as an installation source if asked, then check again.
5. Accept Android's installer prompt.

The app downloads over the authenticated connection, verifies SHA-256 and package/version metadata, and passes the APK to Android's PackageInstaller. Android verifies signing compatibility. Ordinary app updates are user-approved; this implementation does not attempt silent installs.

The first install must be transferred manually. Updates are manually checked, not automatically polled. Publishing during a download can produce a hash mismatch; checking again after publishing resolves it. The update directory serves one current release.

## Data and troubleshooting

Conversation text is stored in the app's private preferences; Android backup/transfer is excluded. The bearer token is encrypted with Android Keystore. New conversation clears the local chat but cannot retract prompts already processed by Codex.

The companion retains up to 100 jobs in memory, with completed jobs expiring after an hour on subsequent requests. A restart drops jobs. The client retries with the same request ID to avoid duplicate work while a job is retained. When the companion restarts or a job expires, Retry resubmits it. Only one Codex query runs at once.

Codex uses an ephemeral session, an empty temporary workspace, read-only sandbox, disabled shell/app/browser/computer/multi-agent features, and ignores the user's normal Codex config/rules. This is a chat prototype, not a hardened multi-tenant service. It still runs as your Mac user and uses your Codex authentication; deploy only for trusted personal devices.

- Connection failure: check Tailscale, Mac sleep/login state, service logs, HTTPS address, and token.
- Runner failure: run `codex login status` on the Mac and check that its CLI supports the documented flags.
- Busy: another query is running; retry shortly. Clearing a conversation does not cancel an already running Mac query.
- Lost pairing: re-enter the token. To rotate it, replace `.local/token` with a fresh cryptographically random token, restart the companion, and pair the phone again.
- No update: confirm the release script ran in the same checkout used by the companion.

References: [Codex non-interactive mode](https://learn.chatgpt.com/docs/non-interactive-mode), [Tailscale Serve](https://tailscale.com/docs/reference/tailscale-cli/serve), [Android PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller).
