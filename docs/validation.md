# Validation

## Automated checks

- Backend tests cover bearer authentication, conversation validation/limits, idempotent submission, conflicting IDs, concurrent query rejection, sanitized runner failures, job expiry, release metadata, stdin-based Codex invocation, and process timeouts.
- Android debug build and lint are run locally and in GitHub Actions. Lint permits warnings for English-only strings and a newer available Gradle version; no lint errors are baselined or suppressed.
- Release APK is built with the personal signing key and checked with `apksigner verify`.

## Device smoke test

`scripts/smoke-android.py` installs and clears the debug app on `emulator-5554` (override `ANDROID_SERIAL` and `ADB` if needed), configures the local companion, requests a real Codex reply, then restarts the app and checks conversation persistence. It consumes Codex usage and is deliberately not part of CI.

The script uses UI automation, not a mock client. The companion must be running on port 9137, with `.local/token` already created. Debug-only HTTP uses `10.0.2.2`, Android Emulator's host address. Do not point this script at a personal phone: it clears the debug app's data.

## Observed locally

A real Codex query succeeded directly, then the Android emulator smoke test passed pairing, chat, and history restoration after process restart. The authenticated Tailscale HTTPS health endpoint also returned 200. These are separate checks; the initial emulator chat used host-loopback HTTP in the debug build.

The release app also fetched an update over the Tailscale HTTPS endpoint, verified it, presented Android’s installer, and successfully upgraded from internal versionCode 1 to 2 in the emulator. `scripts/smoke-update.py` reproduces the flow when an older signed release is installed and a newer one is published. It requires `STILL_TEST_URL` and clears the emulator release app data.

## Limits

An emulator cannot establish real-phone reliability, background behavior under every OEM, or real-device Tailscale connectivity. Phone-control capabilities are not implemented or claimed. An OTA install should also be exercised on the target phone before depending on it for routine updates.
