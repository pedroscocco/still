---
# still-ept5
title: Habit widget on the home screen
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

- [x] Today's habits at a glance
- [x] `HabitWidget` (AppWidgetProvider): "Habits", the count, up to 6 habits with their squares (wash, ink rising, solid ink with the check), "and N more"
- [x] Tapping opens Still's Habits page (`OPEN_HABITS` action in MainActivity)
- [x] Updates on habitsChanged (StillApp → `HabitWidget.watch`), every 30 min, and just after local midnight
- [x] Light and dark checked on the emulator (live switch), Recursive type

## Summary of Changes

- `HabitWidget` and its layouts and drawables (`widget_habits.xml`, `widget_habit_row.xml`, `widget_mark_*`, `widget_paper`, `xml/habit_widget.xml`), registered in the manifest. It works on home and keyguard, is resizable, and its picker preview is a picture of the widget.
- Launchers don't load an app's fonts, so text is drawn in Recursive as white glyph bitmaps and tinted with `RemoteViews.setColorStateList` using the day and night colours. Light and dark switch live without Still.
- `StillApp` starts the habitsChanged watch when a widget is placed. `MainActivity.handle` opens the Habits page for `HabitWidget.OPEN_HABITS`. An inexact RTC alarm just after local midnight turns the day even when Still isn't running.
- Tested on the emulator with the Pixel launcher: placing it, tapping it to open the Habits page, ticking a habit to update it, switching dark and light.
