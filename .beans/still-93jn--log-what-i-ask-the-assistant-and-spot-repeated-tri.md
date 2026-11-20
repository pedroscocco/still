---
# still-93jn
title: Log what I ask the assistant and spot repeated tries
status: in-progress
type: feature
priority: normal
created_at: 2026-11-20T08:35:42Z
updated_at: 2026-11-20T08:36:25Z
---

Phone report 084e652f-4315-407d-b8bd-1e766ef5e4fb. Pedro wants every request he sends the assistant logged (text, outcome, actions) so repeated tries (e.g. 3-4 tries to open WhatsApp) can be found and reviewed.

## Checklist

- [x] Phone: one record per request (text, raw transcript, mode, outcome, timings, build) in a private outbox
- [x] Phone: don't show a connection error when the stream is cut after an action; log it
- [ ] Companion: POST/GET /v1/requests, stored in .local/observability/requests.json
- [ ] inspect.mjs: `requests [--since 7d]` and `requests repeats`
- [ ] Backend tests
- [ ] Docs (implementation.md, README) and What's new entry
- [ ] Validations (backend tests, assembleDebug, lintDebug)
