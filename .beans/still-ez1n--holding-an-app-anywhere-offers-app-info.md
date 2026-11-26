---
# still-ez1n
title: Holding an app anywhere offers App info
status: completed
type: bug
priority: normal
created_at: 2026-11-26T09:28:10Z
updated_at: 2026-11-26T09:30:45Z
---

Report bc9bb31c (0.10.6): when Pedro presses and holds an app he needs to get to App info / the app's settings. All apps already has it (MainActivity.appMenu); the shortcut sheet's tiles and find results (ShortcutSheet manage/long-press) and any other place an app is held don't.

- [x] One shared app menu with App info wherever an app is held
- [x] Keep each place's existing hold actions (reorder, remove, etc.)
- [x] Emulator screenshots + check-motion on the menu
- [x] What's new

## Summary of Changes

- New `AppMenu`: one paper dialog (`Ink.show`) titled with the app's name, an optional soft note, the place's own choices, and App info last (`ACTION_APPLICATION_DETAILS_SETTINGS`). Diagnostics `app_menu` / `app_info` with the place.
- All apps: same choices as before (Add to / Remove from shortcuts, App info), now in the shared menu.
- Shortcut sheet pebbles: Remove from shortcuts, Reorder shortcuts (opens Settings › Shortcuts), App info.
- Sheet find results: Add to / Remove from shortcuts, App info.
- Settings › Shortcuts: a row held without moving opens the menu (Remove from shortcuts, App info); hold and drag still reorders (Reorder only calls the long-press when the row wasn't moved). "Add an app" rows gained the menu (Add to shortcuts, App info).
- Composer suggestion pills on home gained the menu (Add to / Remove from shortcuts, App info).
- Not changed: Catch-up items (their hold corrects sorting; they're notifications, not apps), habit/block app pickers (Android list dialogs, items can't be held).
- DESIGN.md, docs/implementation.md, What's new 0.10.7 entry (`app-info-anywhere.jpg`).
- Checked on an emulator in light and dark; check-motion: the menu uses the same system dialog fade as before, matching the base build's open/close curves; animations off it appears and goes at once.

