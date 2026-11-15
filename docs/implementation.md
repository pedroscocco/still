# First-version implementation

## Components

`android/` is a native Android application (Java 17, Android 13+, SDK 36, arm64-v8a). `MainActivity` provides Home, Assistant, Answer, Settings, and All apps views. `ChatGpt` handles ChatGPT sign-in and model requests, `Assistant` builds the single-turn request, `Actions` validates and executes tool calls, `Dictation` downloads the speech model and runs it, and `Weather` fetches current conditions. `Api` talks to the optional Mac companion, `Secrets` encrypts tokens with Android Keystore, and `Updater` installs signed APKs (automatically in `onStop`, via `PackageInstaller` with `USER_ACTION_NOT_REQUIRED`).

## Assistant on the phone

Sign-in mirrors the Codex CLI's "Sign in with ChatGPT": OAuth 2.0 with PKCE (S256) against `auth.openai.com`, using the Codex public client ID and scopes `openid profile email offline_access`. `ChatGpt.beginSignIn` binds a one-shot listener on `127.0.0.1:1455` and opens the browser. The callback must carry the same random `state`. The listener only records the code; its page sends the browser back to `still://signed-in`, and `ChatGpt.finishSignIn` exchanges the code at `/oauth/token` from `onResume`, with retries. Android may block network access for a background app, so the exchange can't happen while the browser is in front (0.4.0 failed this way on the phone with `UnknownHostException`). The listener closes after one callback or 10 minutes. Access, refresh, and ID tokens are encrypted with Keystore. Access tokens refresh (JSON `grant_type=refresh_token`) within five minutes of expiry or after a 401; refresh tokens rotate. A rejected refresh signs the user out. The greeting uses the first name from the ID token unless one is set in Settings.

Each prompt is a single, stateless `POST https://chatgpt.com/backend-api/codex/responses` (`stream: true`, `store: false`, `model: gpt-6.1-terra`, `reasoning.effort: low`). It sends the headers `chatgpt-account-id`, `OpenAI-Beta: responses=experimental`, and `originator: codex_cli_rs`, plus `prompt_cache_key` per device. The instructions hold the stable parts (rules, installed apps as `label: package`, deep-link patterns for known installed apps, the user's "About you" text) so they cache. The user message adds the local time. Text deltas stream onto the answer screen. The first completed function call is the action, and anything else is ignored. This endpoint is undocumented and unsupported for third-party clients; it may change, be rate-limited, or be refused.

Tools (strict JSON schemas), validated in `Actions.intent` regardless of what the model says:

- `open_app(package)`: must have a launcher intent; not Still itself.
- `open_link(url, package|null)`: `ACTION_VIEW` + `BROWSABLE`. `http`, `intent`, `file`, `content`, `javascript`, `data`, `about`, `chrome`, `android-app`, and `package` schemes are refused. The link must resolve to an installed activity (optionally the given installed package). `tel:` opens the dialer and never places a call.
- `share_text(package, text)`: `ACTION_SEND` text/plain to an installed package, at most 4,000 characters.
- `set_timer(seconds, label|null)`, `set_alarm(hour, minute, label|null)`: `AlarmClock` intents with `SKIP_UI=false`, so the clock app shows them.
- `add_event(title, start, end|null, location|null)`: `ACTION_INSERT` into the calendar UI for the user to save.

Nothing is sent, booked, or bought automatically. An exact app name, or "open <name>", launches locally without the model. Answer screens offer **Continue in ChatGPT** (`https://chatgpt.com/?q=<prompt>`) and **Done**; there is no second turn.

The round button under the composer dictates while it's empty and becomes a send button once there's text. After an action (a model tool call or an exact app name), Still goes home and remembers the request. If Still is back in view within 30 seconds (`MainActivity.RETURN_WINDOW_MS`, by Back or the Home button), that quick return is taken as a sign the action was wrong: the assistant opens with the request in the composer, "Opened <app>. Not what you wanted?", **Try something else**, and **Clear**. Try something else sends the same prompt again with a note naming the tool and package it used (never the link or text) and asking for a different action or a text answer; the result still goes only through the validated tools. Editing the request hides the options. Returning later, or leaving that screen for more than 30 seconds, lands on a clean home screen and an empty composer. Diagnostics record prompt and answer lengths, tool names, target packages, timings, and HTTP statuses, never prompt or answer text.

## Dictation

`Dictation` uses sherpa-onnx 2.0.1 (static ONNX Runtime) with `csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8` at revision `ed5d7456…`. The four files (670,576,784 bytes) download with HTTP Range resume, are checked against pinned SHA-256 hashes, and then a `verified` marker is written. Recording is 16 kHz mono PCM (`VOICE_RECOGNITION` source), up to two minutes. Tap to start and tap to stop; the text is appended to the composer for editing and sending. The model loads when you tap the microphone, while you speak (about 700 MB of memory), and is released when Still leaves the screen. Nothing heavy runs when Still or the assistant opens: the installed-app list, Keystore reads (greeting name, companion token), the update check, and diagnostics file writes all run off the main thread. Debug builds accept a `debugTranscribe` WAV for tests.

## Home and weather

`Weather` uses the freshest last-known coarse location (or requests one), rounds it to two decimals, and calls Open-Meteo. The result is cached for 30 minutes and shown for up to three hours. Location is requested once on first launch; Settings can request it later. Greetings come in three variants per part of the day, chosen by day and two-hour block.

## What's new

`WhatsNew` shows a bottom-sheet card on the home screen once per new entry. Entries ship inside the APK: `android/app/src/main/assets/whatsnew/entries.json` (newest first) with images beside it. Each entry has `id`, `version`, `date`, `title`, one to four `points`, and either an `image` (a cropped emulator screenshot, `scripts/whatsnew-shot.py`) or an `icon` (`still`, `wave`, `mic`, `report`, `update`), plus optional `reports` (ids of in-app reports the change fixes). `backend/test/whatsnew.test.mjs` checks the file.

Why bundled rather than served by the companion: the companion is optional (the assistant works without it), the card describes the build it ships in, and it has to work offline right after a background install. No protocol is needed for entries or images, and a few small JPEGs don't matter beside the 24 MB speech engine. The cost is that an entry can only change with a release, which is when it's meant to change.

After an update, `onResume` on the home page opens the card if any entry id isn't in the `whatsNewSeen` preference. It starts at the newest entry and marks every entry seen when closed; the arrows (or a sideways swipe) step through the rest, labelled by version and date. A fresh install marks everything seen without showing it (the card is for updates). Settings › About › What's new reopens it with every entry.

A report a change fixes is shown as "Fixed · you reported this on <date>" with the note quoted. The note never goes in the APK or Git: the phone keeps the id, time and note of each report it sends (newest 50, in its private preferences), and for reports it doesn't know (filed before 0.5.0 or from another phone) it asks the paired companion with `GET /v1/reports?ids=`. Unpaired, it shows "Fixed" without the quote. Debug builds accept a `debugWhatsNew` extra naming a file in the app's files directory to use instead of the bundled entries, for testing.

## Mac companion

`backend/server.mjs` is a dependency-free Node HTTP service, now used for OTA updates, diagnostics, and reports. Its Codex job endpoints (`/v1/jobs`, `backend/runner.mjs`) remain for older app versions but aren't used from 0.4.0.

## HTTP contract

All routes require `Authorization: Bearer <token>`. Responses use `Cache-Control: no-store`. There is no browser UI or CORS access.

- `GET /v1/health`: service version and runner name. This tests the connection, not a model invocation.
- `POST /v1/jobs`: `{ "id": "<uuid>", "messages": [{ "role": "user", "content": "..." }] }`. Returns 202 with ID/status for a new job; identical retries return 200. A changed payload under the same ID returns 409.
- `GET /v1/jobs/<id>`: `running`, `done` with `answer`, or `failed` with a sanitized `error`. Unknown/expired jobs return 404.
- `GET /v1/update`: versionCode, versionName, applicationId, sha256 for the published release.
- `GET /v1/update/apk`: authenticated APK bytes.
- `POST /v1/diagnostics`: `{ "events": [...] }`, 1–50 events. Each event keeps only known fields (id, at, kind, level, device, session, build, screen, name, detail, stack, requestId, status, durationMs); anything else is dropped. Kinds: `screen`, `action`, `network`, `error`, `crash`, `process_exit`, plus companion-generated `server_request` and `runner`. Duplicate IDs are ignored. A `crash`, any `fatal` event, or a runner failure also opens a report.
- `GET /v1/diagnostics?device=&session=&after=`, `GET /v1/diagnostics/summary`: recent events and 24-hour error/open-report counts.
- `POST /v1/reports`: `{ id, at, kind: bug|request|design|other, note, device, session, build, screen, events, log, screenshot?, annotated? }`. Images are base64 JPEG, max 2 MB each; resubmitting an ID returns `duplicate: true`.
- `GET /v1/reports?status=&ids=a,b` (ids: only those reports, at most 50; What's new uses it to quote the reports a change fixed), `GET /v1/reports/<id>` (with events near the report's time), `GET /v1/reports/<id>/screen|marked`, `PATCH /v1/reports/<id>` `{ status: new|in_progress|done|wont_fix, resolution }`.

Invalid diagnostics/reports return 400 and the phone drops them; storage failures return 503 and the phone retries.

Messages must alternate user/assistant and end with user. Limits: 40 messages, 16,000 characters per message, 48,000 content characters total, 200,000 request bytes, one concurrent runner, and 100 retained jobs. Runner timeout is three minutes. Model output is capped at 128,000 bytes.

## Diagnostics and reports

`Diagnostics` (installed by `StillApp` before any activity) appends events to a private outbox file and uploads it on resume, after errors, and after reports. A default uncaught-exception handler writes crashes synchronously; ANRs, native crashes, and OS kills come from `ApplicationExitInfo` on the next launch. `Api` logs each request's route, status, duration, and request ID (also sent as `X-Still-Request-Id`, which the companion records). Diagnostic uploads aren't themselves logged, to avoid loops while offline. Events hold names and lengths, never chat text or tokens. Launched app package names are recorded.

`Shake` detects three jolts above 2.2 g within 0.9 s while Still is in the foreground. `ReportDialog` shows the `PixelCopy` screenshot taken just before it opened, with pen/circle markup, undo, and a screenshot on/off toggle. Its mic dictates the note with the same on-device model and controls as the assistant (tap to start, tap to stop, text appended to the note); without the model it offers the download and shows its progress, and it asks for the microphone itself (request code 3, forwarded by `MainActivity`). Debug builds accept a `debugReportTranscribe` WAV that opens the report and dictates it into the note. Reports attach the last 40 events from this run and Still's own logcat lines, are saved to the outbox first, and are retried for up to seven days (20 at most).

The companion stores data in `.local/observability/` (`events.json`, 14 days or 5,000 events; `reports/<id>/report.json` with `screen.jpg`/`marked.jpg`, 300 reports max). Successful GETs (chat polling) aren't logged. `node scripts/inspect.mjs summary | reports [status] | report ID | events [device] | update ID STATUS [resolution]` reads it through the local service.

### Report heartbeat

A LaunchAgent (`dev.still.report-heartbeat`, installed from the deployed checkout with `scripts/install-heartbeat.sh`) runs `scripts/report-heartbeat.mjs` every 5 minutes. The script has no dependencies and only reads `.local/observability/reports/*/report.json`, so a check that finds nothing does no network work. When a report is `new` and hasn't been announced, it POSTs `{"event":"still.reports.new","count":N,"reports":[ids]}` (every report still `new`) to the URL in `.local/reports-webhook-url`, a T3 Code scheduled task bound to the coordinator thread. That URL holds a token, so the script never prints it or report contents. A report still `new` an hour after it was announced is sent again; handled reports are forgotten. Announcements are kept in `.local/state/report-heartbeat.json` and the log is `.local/logs/dev.still.report-heartbeat.log`. A failed or non-2xx POST is retried on the next beat. `--dry-run` prints what it would send without sending or changing state; `scripts/install-heartbeat.sh uninstall` removes the job.

## Boundaries and next steps

The model can only use the tools above; new capabilities must be added as validated tools, never by interpreting free text. The assistant has no memory between prompts, no access to personal services, and no automatic send/purchase actions. Content recommendations ("something to read") currently rely on the model's general knowledge plus the "About you" text, not a library.

No push notifications, app blocking, work-profile apps, custom lock screen, or conversation history. UI strings are English-only.

Future device control must define authorization, user confirmation, execution receipts, and how to handle locked/offline phones. Device-owner enforcement remains separate from launcher visibility. A GUI Mac companion can later wrap the current service without replacing the protocol.
