---
# still-apof
title: 'Habits: steps, workout and meditation from Health Connect'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:47:02Z
parent: still-v7dn
blocked_by:
    - still-o30g
---

- [x] Health Connect permissions flow (steps, exercise sessions, mindfulness sessions) with a calm explanation
- [x] Sources: steps today, workout minutes today, meditation minutes today
- [x] Refresh when Still comes to the foreground and when a blocked app is opened (foreground: via Habits.refresh on resume; on a blocked app opening, Blocks calls Habits.refresh, which reaches this source)
- [x] Handle Health Connect missing / permission denied gracefully


Review notes: framework Health Connect API is Android 14+; minSdk is 33. Prefer the framework API (no new dependency) and show the kinds as unavailable on 13. available() must be cheap: cache the permission check. Backfill yesterday's final value via the day-aware reporter.

## Summary of Changes

- **API decision:** framework Health Connect (`android.health.connect`), no new dependency. Android 13: all three kinds unavailable, "Needs Android 14". Mindfulness needs API 36 or Health Connect mainline extension 15 on 14/15 (`SdkExtensions.getExtensionVersion(U) >= 15`); without it only meditation is unavailable ("Needs a Health Connect update").
- `HealthSource`: per-kind availability from `checkSelfPermission` (health permissions are platform runtime permissions on 14+), cached 1.5 s and re-checked on refresh/access results. Refresh aggregates (STEPS_COUNT_TOTAL, EXERCISE_DURATION_TOTAL, MINDFULNESS_DURATION_TOTAL; minutes floored) for today since midnight of `Habits.today()` and for yesterday (backfill); `done` exactly once, also on errors/no permission/no manager. Background reads fail with a security error and are ignored quietly.
- Asking: `requestPermissions` with `HEALTH_REQUEST` opens Health Connect's screen. Health Connect treats "Don't allow" as final (found on the emulator), and its per-app page (`ACTION_MANAGE_HEALTH_PERMISSIONS`) needs a system permission, so Still remembers declined kinds and the next tap opens Health Connect's home (fallback: app info). Granting a kind clears it from the declined list, so a later revoke gets the normal screen again.
- `HealthRationaleActivity` + `ViewPermissionUsageActivity` alias (VIEW_PERMISSION_USAGE / HEALTH_PERMISSIONS), required by Health Connect, in Still's ink-on-paper style: data stays on the phone, read-only.
- Manifest: READ_STEPS, READ_EXERCISE, READ_MINDFULNESS. Debug only: WRITE_* and `HealthTestWriter` (inserts test records via `am start ... --ei steps/workout/meditation/daysAgo`).
- **Shared code, smallest additive changes:** `HabitSource` gained default `available(Context, Kind)` / `unavailableNote(Context, Kind)` (one source, three separately-permitted kinds); `Habits.available/unavailableNote(kind)` call them and `refresh` asks only for habits of available kinds. `MainActivity.onRequestPermissionsResult` forwards `HEALTH_REQUEST` to `accessResult` (health permissions don't come back through onActivityResult). Docs updated.
- Tests: `HealthSourceTest` (unit conversion, permissions, Habits per-kind availability/refresh). Emulator (API 36, Still_apof AVD): partial grant (steps only), deny → settings → grant, progress + auto-tick for all three kinds, overlapping sessions de-duplicated, live update on return to Still, yesterday's backfill written, revoke → row shows "Allow Health Connect" → tap → permission screen → back to counting, privacy link opens the rationale screen.
- Not tested: Android 13 and 14/15 devices (no extension-15 path or "Needs Android 14" seen live), Health Connect disabled/missing (not possible on 14+ emulator images), a real phone.
- What's new: `0.8.0-health-habits` with `health-habits.jpg`.
