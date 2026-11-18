---
# still-z48w
title: 'Habits foundation: review fixes before fan-out'
status: in-progress
type: task
tags:
    - phase-1
created_at: 2026-11-18T11:20:44Z
updated_at: 2026-11-18T11:20:44Z
parent: still-v7dn
---

Contract fixes from the review of the habits foundation, before Health Connect, time-in-app and Blocks build on it in parallel.

## Must fix
- [ ] 1. Reports carry a day and the habit they were asked for: `progress(Habit asked, LocalDate day, int value)`; Habits.report drops the value if the stored habit now has a different kind or app; a day that isn't today is written into that day's record (backfill)
- [ ] 2. Refresh has a completion signal: `HabitSource.refresh(..., Runnable done)` called exactly once even on failure; `Habits.refresh(Runnable whenDone)` on the main thread when all finish or after ~3 s; document that `available()` is cheap and synchronous
- [ ] 3. Reliable new-day signal: drop the postDelayed midnight timer, keep lastNotifiedDay, register TIME_TICK / TIME_CHANGED / TIMEZONE_CHANGED from the application context, also check from MainActivity.onResume; on a new day call changed() and refresh(); home re-renders the habit line on resume
- [ ] 4. No lock checks inside the Habits monitor: evaluate HabitLocks before synchronized sections; document that Blocks must never call Habits while holding its own lock

## Add
- [ ] 5. `LocalDate Habits.today()`, the single source of the day for everyone, including Blocks
- [ ] 6. Automatic progress keeps the day's maximum; a lower out-of-order value never lowers it; reset when kind or app changes
- [ ] 7. `HabitSource.requestAccess(Activity, Runnable done)` (default: done); HabitsPage makes an unavailable kind's row tappable and calls it; a habit whose source became unavailable shows its unavailableNote in its row
- [ ] 8. Rename `inUseByBlock` to `heldByLock`, returning a floor (minimum target, plus whether it can be deleted or change kind) or null; stub returns null
- [ ] 9. Docs in docs/implementation.md#habits: unlock/banking state lives in Blocks keyed by day, block and habit id, granted once per habit per day, never on done/undone transitions; Blocks reconcile on habitsChanged; a deleted habit id counts as not required; a "time in app X" habit can't gate a block containing X
- [ ] 10. Small fixes: `created` date on Habit (back-filled); remove the habit listener in MainActivity.onDestroy

## Validation
- [ ] Unit tests for 1, 2, 3 (fake clock), 4 and 6
- [ ] assembleDebug, lintDebug, testDebugUnitTest; backend tests; quick look on own AVD
