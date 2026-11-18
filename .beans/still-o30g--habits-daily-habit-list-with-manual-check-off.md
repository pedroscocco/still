---
# still-o30g
title: 'Habits: daily habit list with manual check-off'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:16:17Z
parent: still-v7dn
---

Foundation every other Habits-first task builds on.
- [x] Habit model: name, kind (manual / steps / workout minutes / meditation minutes / time in an app), daily target, optional app package
- [x] Stored on the phone, survives restarts; resets each local day; keeps daily history (for heatmaps later)
- [x] A source interface so automatic kinds (Health Connect, app usage) plug in and report today's progress
- [x] Habit list in Still: today's habits with progress, tap to check off manual ones; add / edit / delete habits
- [x] One call other features use: is habit X done today, how many are done
- [x] Tests, docs/implementation.md section

## Summary of Changes

The habit model, storage, query API, source plug-in points and the habit surfaces. Full API in docs/implementation.md#habits.

- `Habit` (model + `Habit.Kind`: MANUAL, STEPS, WORKOUT_MINUTES, MEDITATION_MINUTES, APP_MINUTES; validated create/edit; JSON).
- `Habits` (shared store and query API): synchronous cached reads (`isDoneToday`, `progressToday`, `doneCount`, `count`, `allDone`, `day`, `history`), writes (`add`, `update`, `delete`, `move`, `check`, `report`), `refresh()` for sources, listeners on the main thread (also fired at local midnight), `inUseByBlock`. Stored in private SharedPreferences: `habits/list` and one JSON object per local date in `habit_days` (progress, target that day, done); 800 days kept.
- Plug-in points, one file per parallel task: `HabitSource` interface + `HabitSources` (kind → source); `HealthSource` STUB (Health Connect task), `AppTimeSource` STUB (time-in-app task), `HabitLocks.locked` STUB returning false (Blocks task; `Habits.update` refuses easier edits and `delete` refuses while it's true).
- UI in `HabitsPage`, wired from `MainActivity` (pages `habits` and `habit`, Settings › Home › Habits, refresh on resume).
- JVM unit tests: `android/app/src/test/.../HabitsTest.java` (8 tests; adds `junit` and `org.json` as test-only dependencies). DESIGN.md (Habits, check-off moment, home rule), PRODUCT.md screens, docs/implementation.md#habits.

**Where it lives, and why.** Home stays as it was until a habit exists; then it gets one line under the weather in the data voice ("1 of 3 habits done", later "Habits done for today"). It's a fact about the day like the date and weather, so it belongs in that block rather than as a widget or a second control near the pebble; it asks for no more attention than the date does. Tapping it opens the Habits page (a page one level deep, like Settings), which is where ticking off and add/edit/delete happen. Settings › Home › Habits is the way in before the first habit. Blocks can later point their block screen at the same page.

**Check-off delight.** The habit's square fills with ink like water, the check presses in with the spring, one ring spreads out like a drop landing, and a CONFIRM haptic; then stillness. Automatic habits show the same square as a water level.

**Shared code touched (additive):** `MainActivity` (home line, two pages, back handling, a Settings link, `Habits.refresh()` in `onResume`), `android/app/build.gradle` (test-only dependencies).

**Deferred:** reordering in the UI (`Habits.move` exists) → "Habits: reorder habits on the Habits page". Heatmap is already "Habit heatmap and weekly screen time per app". Midnight rollover was checked with unit tests (injected clock), not live on the emulator.

## What's new

Title: Habits, ticked off from home
- Add the few things you want done each day; home shows how many are done.
- Tap a habit to tick it off.
- Long-press one to change or delete it.

Image: `android/app/src/main/assets/whatsnew/habits.jpg` (emulator, sample habits).
