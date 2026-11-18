---
# still-z48w
title: 'Habits foundation: review fixes before fan-out'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:20:44Z
updated_at: 2026-11-18T11:29:50Z
parent: still-v7dn
---

Contract fixes from the review of the habits foundation, before Health Connect, time-in-app and Blocks build on it in parallel.

## Must fix
- [x] 1. Reports carry a day and the habit they were asked for: `progress(Habit asked, LocalDate day, int value)`; Habits.report drops the value if the stored habit now has a different kind or app; a day that isn't today is written into that day's record (backfill)
- [x] 2. Refresh has a completion signal: `HabitSource.refresh(..., Runnable done)` called exactly once even on failure; `Habits.refresh(Runnable whenDone)` on the main thread when all finish or after ~3 s; document that `available()` is cheap and synchronous
- [x] 3. Reliable new-day signal: drop the postDelayed midnight timer, keep lastNotifiedDay, register TIME_TICK / TIME_CHANGED / TIMEZONE_CHANGED from the application context, also check from MainActivity.onResume; on a new day call changed() and refresh(); home re-renders the habit line on resume
- [x] 4. No lock checks inside the Habits monitor: evaluate HabitLocks before synchronized sections; document that Blocks must never call Habits while holding its own lock

## Add
- [x] 5. `LocalDate Habits.today()`, the single source of the day for everyone, including Blocks
- [x] 6. Automatic progress keeps the day's maximum; a lower out-of-order value never lowers it; reset when kind or app changes
- [x] 7. `HabitSource.requestAccess(Activity, Runnable done)` (default: done); HabitsPage makes an unavailable kind's row tappable and calls it; a habit whose source became unavailable shows its unavailableNote in its row
- [x] 8. Rename `inUseByBlock` to `heldByLock`, returning a floor (minimum target, plus whether it can be deleted or change kind) or null; stub returns null
- [x] 9. Docs in docs/implementation.md#habits: unlock/banking state lives in Blocks keyed by day, block and habit id, granted once per habit per day, never on done/undone transitions; Blocks reconcile on habitsChanged; a deleted habit id counts as not required; a "time in app X" habit can't gate a block containing X
- [x] 10. Small fixes: `created` date on Habit (back-filled); remove the habit listener in MainActivity.onDestroy

## Validation
- [x] Unit tests for 1, 2, 3 (fake clock), 4 and 6
- [x] assembleDebug, lintDebug, testDebugUnitTest; backend tests; quick look on own AVD

## Summary of Changes

All ten items done; API in docs/implementation.md#habits.

- `HabitSource.Reporter.progress(Habit asked, LocalDate day, int value)`; `Habits.report(Habit, LocalDate, int)` drops late answers for a habit now measured differently, future days, days before `created` or past kept history; backfills past days (keeping that day's target); keeps the day's maximum.
- `HabitSource.refresh(Context, List<Habit>, Reporter, Runnable done)`; `Habits.refresh(Runnable whenDone)` (main thread, once, all done or 3 s, at once if nothing to ask; a throwing source counts as done). `available()` documented cheap/synchronous/cached.
- `Habits.checkDay()`: the midnight timer is gone; `Habits.get` registers TIME_TICK, TIME_CHANGED, TIMEZONE_CHANGED and DATE_CHANGED on the application context; MainActivity.onResume calls it, then re-renders the habit line or page.
- `HabitLocks.held(Context, id)` → `HabitLocks.Hold(int minTarget, boolean removable)` or null (stub null); `Habits.heldByLock(id)` replaces `inUseByBlock`; asked outside the Habits monitor (a test asserts it).
- `LocalDate Habits.today()`.
- `HabitSource.requestAccess(Activity, Runnable done)` and `accessResult(Activity, int, int, Intent)` (defaults: done / false); request codes in HabitSources; MainActivity.onActivityResult forwards results. HabitsPage: unavailable kinds and rows of unavailable habits are tappable and ask; those rows show `unavailableNote`; the edit page re-checks kinds via a listener.
- `Habit.created` (in `Habit.create(..., LocalDate created)`), back-filled from first history day or today; listener removed in onDestroy.
- Docs: locking rule, Blocks rules (banking state in Blocks keyed by day/block/habit id, once per habit per day, reconcile on habitsChanged, deleted id = not required, app habit can't gate a block containing that app).
- Tests: 16 JVM tests (8 new).

**Shared code touched:** MainActivity (onResume day check and re-render, onActivityResult forwarder, onDestroy, edit page listener).

**Validation:** assembleDebug, lintDebug, testDebugUnitTest pass; backend 16/16 pass. On my own AVD (5556, now deleted): the stored habits got `created` back-filled, an APP_MINUTES row shows "Coming soon", tapping it and the unavailable kinds doesn't crash, and setting the clock past midnight (root `date`) flipped home from "1 of 2" to "0 of 2" while it stayed on screen. Not tested on the device: a real source's requestAccess or accessResult (stubs only).
