# First-version implementation

## Components

`android/` is a native Android application (Java 17, Android 13+, SDK 36). `MainActivity` provides Home, Apps, Settings, and Assistant views. `Api` owns authenticated HTTP, `Secrets` stores the pairing token using Android Keystore, and `Updater` delegates signed APK installation to Android.

`backend/server.mjs` is a dependency-free Node HTTP service. `backend/runner.mjs` executes a fresh `codex exec` for each turn, sending a bounded conversation over stdin and reading the final response file. All turns run on the Mac; there is no on-phone model or direct model API credential in the app.

An async job protocol avoids holding mobile requests open during inference. Jobs are polled, and request IDs allow retry after a connection interruption. The phone owns conversation state and sends recent complete turns; older pairs are dropped to stay within the request budget. The model is the CLI's default when user config is ignored; this first version does not expose model selection.

## HTTP contract

All routes require `Authorization: Bearer <token>`. Responses use `Cache-Control: no-store`. There is no browser UI or CORS access.

- `GET /v1/health`: service version and runner name. This tests the connection, not a model invocation.
- `POST /v1/jobs`: `{ "id": "<uuid>", "messages": [{ "role": "user", "content": "..." }] }`. Returns 202 with ID/status for a new job; identical retries return 200. A changed payload under the same ID returns 409.
- `GET /v1/jobs/<id>`: `running`, `done` with `answer`, or `failed` with a sanitized `error`. Unknown/expired jobs return 404.
- `GET /v1/update`: versionCode, versionName, applicationId, sha256 for the published release.
- `GET /v1/update/apk`: authenticated APK bytes.

Messages must alternate user/assistant and end with user. Limits: 40 messages, 16,000 characters per message, 48,000 content characters total, 200,000 request bytes, one concurrent runner, and 100 retained jobs. Runner timeout is three minutes. Model output is capped at 128,000 bytes.

## Boundaries and next steps

No phone-control command channel exists yet. Responses are plain text, not executable actions. Add a typed, validated device-action protocol when a concrete action is chosen; do not interpret arbitrary assistant text as commands.

No streaming tokens, push notifications, voice input, app blocking, work-profile apps, custom lock screen, or multi-device conversation synchronization. Favorites are alphabetically displayed. UI strings are English-only. The button is assigned to Assistant; remapping is deferred.

Future device control must define authorization, user confirmation, execution receipts, and how to handle locked/offline phones. Device-owner enforcement remains separate from launcher visibility. A GUI Mac companion can later wrap the current service without replacing the protocol.
