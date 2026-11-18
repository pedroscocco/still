---
# still-apof
title: 'Habits: steps, workout and meditation from Health Connect'
status: in-progress
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:30:48Z
parent: still-v7dn
blocked_by:
    - still-o30g
---

- [ ] Health Connect permissions flow (steps, exercise sessions, mindfulness sessions) with a calm explanation
- [ ] Sources: steps today, workout minutes today, meditation minutes today
- [ ] Refresh when Still comes to the foreground and when a blocked app is opened
- [ ] Handle Health Connect missing / permission denied gracefully


Review notes: framework Health Connect API is Android 14+; minSdk is 33. Prefer the framework API (no new dependency) and show the kinds as unavailable on 13. available() must be cheap: cache the permission check. Backfill yesterday's final value via the day-aware reporter.
