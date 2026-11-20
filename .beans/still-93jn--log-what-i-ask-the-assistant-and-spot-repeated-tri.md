---
# still-93jn
title: Log what I ask the assistant and spot repeated tries
status: completed
type: feature
priority: normal
created_at: 2026-11-20T08:35:42Z
updated_at: 2026-11-20T08:47:34Z
---

Phone report 084e652f-4315-407d-b8bd-1e766ef5e4fb. Pedro wants every request he sends the assistant logged (text, outcome, actions) so repeated tries (e.g. 3-4 tries to open WhatsApp) can be found and reviewed.

## Checklist

- [x] Phone: one record per request (text, raw transcript, mode, outcome, timings, build) in a private outbox
- [x] Phone: don't show a connection error when the stream is cut after an action; log it
- [x] Companion: POST/GET /v1/requests, stored in .local/observability/requests.json
- [x] inspect.mjs: `requests [--since 7d]` and `requests repeats`
- [x] Backend tests
- [x] Docs (implementation.md, README) and What's new entry
- [x] Validations (backend tests, assembleDebug, lintDebug)

## Summary of Changes

- **Phone** (`RequestLog.java`, new): one record per assistant request. It holds the text sent (after clean-up), the raw transcript when spoken, the mode (`home_listen`, `composer_typed`, `composer_dictated`, `retry`), the outcome (`opened_by_name`, `action` with tool → target and `blocked`, `answer` with text, `error`, `signed_out`, `cancelled`, `pending`), timings (`ms`, `streamMs`), `tailError` and the build. Records are saved to `files/requests.jsonl` (500 max) and re-saved as the request moves on. `Diagnostics.sendAll` also uploads them to `POST /v1/requests` (two-line additive change). `MainActivity` passes the mode and transcript through `submit`, `sendFromHome`, `openByName`, `ask` and the retry button.
- **Fix (report 084e652f)**: `Assistant.run` called `failed` when the stream broke after an action had run, so coming back after WhatsApp opened showed "Couldn’t reach ChatGPT". After an action, a cut stream now goes to a new `Listener.streamEnded(error)`: it's logged as `assistant_tail_cut` and `tailError`, not shown. `ChatGpt` keeps the IOException as the cause so the log shows the real socket error.
- **Companion** (`backend/requests.mjs`, new): known fields only, latest `updatedAt` wins, 90 days / 5,000 records in `.local/observability/requests.json` (mode 600). Adds `GET /v1/requests` and `GET /v1/requests/repeats`. Grouping: same phone, within the window (5 min) of an earlier try, and one of: Try something else on it; normalised similarity ≥ 0.75; or ≥ 0.4 with the same action.
- **inspect.mjs**: `requests [--since 7d]` and `requests repeats [--since 7d] [--window 5m]` print readable listings (`--json` for raw). `STILL_COMPANION` overrides the URL for testing.
- **Tests**: `backend/test/requests.test.mjs` (5 tests). `smoke-android.py` has a new cut-stream scenario (the fake server resets the socket after an `open_app` call) that checks no error is shown and the log has opened_by_name, action+tailError and retry records.
- **Docs**: implementation.md has a new "Assistant request log" section and the HTTP contract. README mentions it. What's new entry 0.9.3-request-log (icon wave).
- Validation: backend 30/30 pass. assembleDebug + lintDebug pass (no new warnings). smoke-android.py passed on my own AVD (emulator-5558, FAKE_PORT 9193; AVD deleted). Not tested end-to-end: `composer_dictated` and `home_listen` modes (need the speech model). Deferred: suggestion-pill taps (still-h9k6).
