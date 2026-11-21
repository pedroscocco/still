---
# still-16fy
title: Home shows habit progress numbers, not just done
status: completed
type: feature
priority: normal
created_at: 2026-11-21T09:50:51Z
updated_at: 2026-11-21T09:52:02Z
parent: still-v7dn
---

Phone report 080303c8-76c5-4b1c-9862-d88f47dbadf6 (0.9.5). Home currently says '0 of 1 habit done'. Pedro wants the actual metrics, e.g. steps so far toward the goal, and the same for other measured habits.

## Checklist

- [x] Pure formatter for home's habit lines (`HomeHabits`) with locale numbers, units and direction
- [x] Draw it on home (`HabitsPage.homeLine` / `renderHome`): done habits quieter with the hand-drawn check, fold past four
- [x] Tap still opens Habits; updates on `habitsChanged` (refresh on resume), no new polling
- [x] Content descriptions
- [x] Unit tests (`HomeHabitsTest`)
- [x] Verified on emulator: mixed list, long list, all done, dark theme, tap
- [x] What's new entry (0.9.6) with home screenshot
- [x] DESIGN.md and docs/implementation.md

## Summary of Changes

Home's "0 of 1 habit done" line is now a few mono lines, one per habit: the name in a shared soft column, then today's number against the goal in ink ("Steps   6,240 / 8,000", "Meditate   5 / 10 min", "Read   not yet"). Done habits step back to soft at 62% with their number and the accent `ic_check` drawn as an image span (Recursive has no ✓). Up to four habits show whole in order; more show the three still open, then "+2 more" / "+2 done"; five or more all done read "All 5 habits done ✓". A source that isn't counting shows "—". Units: min always, steps/commits only when the name doesn't say so, none for webhooks; numbers use the locale's separators. The whole block stays one tap target to Habits and re-renders on `habitsChanged`, so it follows the existing refresh on resume.

- New `HomeHabits` (pure) + `HomeHabitsTest`; `HabitsPage.homeLine`/`renderHome`; `HabitsPage.summary(habits)` lost its unused home branch (widget call updated); one line in `MainActivity.home()` calls `renderHome`.
- Note: APP_MINUTES in the model counts toward a minimum (done at ≥ target), not "staying under"; the lines follow the model's `done` flag, so they'd follow any future direction change.
- smoke-android.py doesn't check the habit text, so it wasn't run.
