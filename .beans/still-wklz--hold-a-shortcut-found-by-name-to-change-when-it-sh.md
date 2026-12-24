---
# still-wklz
title: Hold a shortcut found by name to change when it shows
status: completed
type: bug
priority: normal
created_at: 2026-12-24T09:30:55Z
updated_at: 2026-12-24T09:37:36Z
---

From a phone report (e07d954b-5d7a-4c9a-8efb-00ed45522c67, build 0.12.0): at 09:23, Slack was hidden by its 9:30 schedule. Pedro found it by name in the shortcut sheet's find, held it (app menu context sheet_find), and the menu had no way to edit its schedule. He expects "When it shows…" there too.

## Checklist
- [x] "When it shows…" in the hold menu for shortcuts found by name (sheet find), including hidden-by-schedule ones
- [x] Same everywhere a shortcut's hold menu appears, consistently
- [x] Checked on the emulator by eye
- [x] What's new entry crediting the report
- [x] Validation per AGENTS.md

## Summary of Changes
- `AppMenu.shortcut(Activity, Ink, app, apps, after)` now builds the shortcut choices for every "hold an app" menu from a pure `AppMenu.offers(isShortcut, full)`: a shortcut gets **When it shows…** then Remove from shortcuts; another app gets Add to shortcuts while there's room. Used by the sheet's find results (`sheet_find`), All apps, the composer pills and Settings › Shortcuts' add rows. The sheet's own shortcuts and Settings › Shortcuts rows already had it.
- The note for a shortcut with times says them and "hidden now" while it's off the sheet (`AppMenu.note`), e.g. "On your shortcuts, hidden now. / Weekdays 9:30–17:30, not on bank holidays".
- Saving from the sheet's find results clears the field and refills the grid, so a shortcut that now shows appears at once.
- New `AppMenuTest`; docs/implementation.md (Shortcuts, Shortcut times, App menu) updated; What's new entry `0.12.1-shortcut-times-anywhere` with `shortcut-find-when.jpg`.
- Checked on emulator (own AVD, since deleted): hidden Calendar found by name → menu → Always show → appears on grid immediately; All apps menus for hidden shortcut, plain shortcut, non-shortcut.
