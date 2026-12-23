---
# still-adzn
title: Shortcuts that only show at certain times (e.g. Slack on weekday working hours, not bank holidays)
status: completed
type: feature
priority: normal
created_at: 2026-12-23T09:30:38Z
updated_at: 2026-12-23T09:44:33Z
---

From a phone report (492f6153-1aca-4111-92e5-99d437472168, build 0.11.0): Pedro wants some shortcuts configurable by time of day, e.g. Slack only from 9:30 to 17:30 on weekdays, excluding bank holidays.

## Checklist
- [x] Per-shortcut schedule: days of week + time window (off by default = always shown)
- [x] Bank holidays excluded (England and Wales), works offline
- [x] Simple way to set it on a shortcut, pleasant, checked on the emulator
- [x] Shortcut appears/disappears at the boundary without a restart
- [x] What's new entry crediting the report
- [x] Validation per AGENTS.md

## Summary of Changes

- `ShortcutTimes` (pure rules + `still` › `shortcut_times` prefs, by package): a `BlockWhen.Window` (days, From–Until, past midnight allowed, belongs to the day it opened) plus "Not on bank holidays". No schedule = always shown. Removing a shortcut drops its schedule.
- `BankHolidays`: England and Wales dates 2026–2029 from gov.uk's bank-holidays.json, bundled; outside that range days are ordinary.
- `ShortcutTimesForm`: "When <app> shows" dialog (day toggles, From/Until tiles with the time picker, holiday switch, Save / Cancel / Always show). Opens from a tap on a row in Settings › Shortcuts and from "When it shows…" in the app menu there and on the sheet.
- Sheet shows only the shortcuts that show now; refills at the next edge while open (delay in the phone's zone) and on resume. No alarms, polling or permissions. Hidden shortcuts still count to the max and are still found by name. Settings › Shortcuts lists each schedule and "hidden now".
- `ShortcutTimesTest` (9 tests): window edges, weekends, holidays, list shape, past-midnight, next edge (incl. Christmas 2026), DST delays, JSON.
- What's new entry `0.12.0-shortcut-times` with `shortcut-times.jpg`; docs/implementation.md › Shortcuts.
- Checked on the emulator (light and dark): sheet hides/shows by schedule, the shortcut left an open sheet at the boundary minute, Save stores the schedule, page shows schedules. No animations added or changed.
- Validation: assembleDebug, lintDebug, testDebugUnitTest (305 tests), compilePlayJavaWithJavac pass. Backend: 45 pass, 2 fail in habits.test.mjs (fixed date 2026-11-18 now outside its window; backend untouched by this bean).
