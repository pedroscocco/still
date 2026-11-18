---
# still-8kkt
title: 'Habits: time spent in an app I pick (read 20 min, Duolingo 15 min)'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:46:32Z
parent: still-v7dn
blocked_by:
    - still-o30g
---

- [x] Usage access permission flow
- [x] Source: foreground minutes today for a chosen app (UsageStatsManager)
- [x] App picker reusing the launcher's app list

## Summary of Changes

- `AppTimeSource` (APP_MINUTES) is real: `available` is an AppOpsManager usage-stats check; `requestAccess` shows a short calm explanation, then opens Settings › Usage access on Still's own page (falls back to the list), and Still re-checks on resume. `refresh` reads `queryEvents` from yesterday's local midnight (per `Habits.today()`) to now on a background thread, pairs ACTIVITY_RESUMED/PAUSED per activity (overlapping activities count once, a lone pause counts from the window start, screen-off/shutdown close spans, an app still open runs to now), reports today and backfills yesterday in whole minutes, and calls `done` once in a `finally`.
- Manifest: `PACKAGE_USAGE_STATS` (with `tools:ignore="ProtectedPermissions"`).
- App picker (HabitsPage, already there): it already used the launcher's list without Still; now one row per app even when an app has several launcher icons.
- Small additive fix in HabitsPage: home's habit line now keeps its spoken label in step with its text (MainActivity only updated the text, so TalkBack read a stale count once progress started changing by itself). MainActivity and Habits untouched.
- Unit tests: `AppTimeSourceTest` (11 cases of the event-pairing math).
- Docs: implementation.md Habits section; What's new entry `0.8.0-app-time-habits` with `app-time-habits.jpg`.
- Tested on emulator (Still_8kkt, API 36): granting access from the dialog; picker; 2 min in Clock → "2 of 1 min · done", home "Habits done for today"; 3 min in Chrome → "3 of 15 min"; renaming keeps progress.
- Not tested: yesterday backfill on a real overnight (covered by unit test for midnight split only); a real phone's OEM usage-access screen; split-screen/PiP.
- Note for the coordinator: the class comment in `HabitSources.java` still says both sources are stubs; left alone to avoid colliding with the HealthSource task.
