---
# still-lot8
title: Habit heatmap and weekly screen time per app
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T13:32:19Z
parent: still-v7dn
blocked_by:
    - still-ti34
---

- [x] Calm history view
- [x] Heatmap data (`HabitHistory`): five weeks, days before `created` and future days blank, today never missed, partial days at that day's target; unit tests including the created boundary
- [x] "x of the last 30 days" (or "x of N days so far" for a young habit); no streaks
- [x] Grid drawn on the Habits page (`HabitHistoryViews`), light and dark checked on the emulator
- [x] Weekly screen time per app (`ScreenTime`): top 5 launcher apps over the last 7 days, minutes a day, reusing `AppTimeSource.read`/`foreground` and its access flow; blocked apps marked "blocked"
- [x] Docs (implementation.md, DESIGN.md, PRODUCT.md) and What's new entry with screenshot

## Summary of Changes

- New `HabitHistory` (pure): builds a five-week grid per habit from `Habits.history`. Days before `created`, or still to come, are BLANK. Today is OPEN until it's done. A day with some progress is PARTIAL, measured against that day's stored target. It also gives the count for the last 30 days, today included and limited to days since the habit began. `HabitHistoryTest` covers the grid shape, locale week start, the created boundary, stale records before `created`, the 30-day count, partial levels and real `Habits` storage.
- New `ScreenTime`: reads usage events for the last 7 local days on a background thread and pairs them with `AppTimeSource.foreground`, keeping only the launcher's apps and never Still. Returns the top 5 by whole minutes, as minutes a day. `ScreenTimeTest` covers it.
- New `HabitHistoryViews`: the "The last five weeks" and "Screen time this week" sections under the Habits page's foot. Without usage access, screen time shows one line and "Allow usage access" (`AppTimeSource.requestAccess`), and loads once access arrives.
- Shared code (small, additive): `AppTimeSource.read` went from private to package-private so ScreenTime can reuse it. `HabitsPage.today` adds the two sections and Reorder, and the hint now mentions dragging. Habits.java and Habit.java are unchanged.
