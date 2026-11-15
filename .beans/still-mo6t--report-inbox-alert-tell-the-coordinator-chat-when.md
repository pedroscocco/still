---
# still-mo6t
title: 'Report inbox alert: tell the coordinator chat when a phone report arrives'
status: in-progress
type: feature
priority: normal
created_at: 2026-11-15T12:40:41Z
updated_at: 2026-11-15T12:43:08Z
---

Copy Cutline's report heartbeat (launchd every 5 min, POST new report ids once to a T3 webhook bound to the coordinator thread; re-send if still new after an hour). Webhook URL in .local/reports-webhook-url (secret).

## Checklist

- [x] `scripts/report-heartbeat.mjs`: read reports on disk, announce new ids once, re-announce after an hour, state in `.local/state/report-heartbeat.json`, `--dry-run`, never print the URL
- [x] `scripts/install-heartbeat.sh` (install/uninstall `dev.still.report-heartbeat`, every 300 s, logs in `.local/logs/`)
- [x] Tests in `backend/test/heartbeat.test.mjs`
- [x] Docs (`docs/implementation.md`) and AGENTS.md
- [ ] Coordinator: merge, deploy to `~/code/still`, run `scripts/install-heartbeat.sh` there, confirm the first ping arrives

## Summary of Changes

Added `scripts/report-heartbeat.mjs` (Node, no dependencies), a port of Cutline's report heartbeat. Each run reads `.local/observability/reports/*/report.json` (or `STILL_DATA_DIR`); with nothing due it does no network work. Due reports trigger one POST of `{"event":"still.reports.new","count":N,"reports":[all new ids]}` to the URL in `.local/reports-webhook-url`; reports still `new` an hour later are re-sent and handled ones are dropped from `.local/state/report-heartbeat.json`. Failures and non-2xx responses are logged without the URL and retried next beat; `--dry-run` sends nothing and writes no state. `scripts/install-heartbeat.sh [uninstall]` manages the LaunchAgent `dev.still.report-heartbeat` (StartInterval 300, RunAtLoad, log `.local/logs/dev.still.report-heartbeat.log`). `backend/test/heartbeat.test.mjs` covers quiet runs, missing webhook, dry run, announce-once, hourly repeat, forgetting handled reports, non-2xx and connection failures, and that no output contains the URL/token or report notes. Not installed yet.
