---
# still-h9k6
title: Log app-suggestion taps in the assistant request log
status: completed
type: task
priority: normal
created_at: 2026-11-20T08:47:34Z
updated_at: 2026-11-20T08:48:29Z
---

Follow-up from still-93jn (Log what I ask the assistant). Tapping an "Open <app>" suggestion pill in the composer launches the app without going through RequestLog, so those tries are missing from `inspect requests repeats`. Left out because the composer suggestions were being reworked in parallel. Once that settles, log the tap as a request (mode composer_typed, outcome opened_by_name, the typed text) with RequestLog.start(...).opened(pkg).

## Summary of Changes
Composer suggestion taps now call RequestLog.start(mode, typed text, transcript, null).opened(pkg) before launching, matching exact-name opens.
