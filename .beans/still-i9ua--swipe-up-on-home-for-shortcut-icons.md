---
# still-i9ua
title: Swipe up on home for shortcut icons
status: completed
type: feature
priority: normal
created_at: 2026-11-20T08:35:42Z
updated_at: 2026-11-20T08:53:38Z
---

Phone report 084e652f-4315-407d-b8bd-1e766ef5e4fb. Swipe up from home shows a few app icons Pedro picks (WhatsApp, Google Maps…), monochrome outline in Still's ink/cobalt style.

## Checklist

- [x] Shortcut store (up to 8, ordered) and icon rendering (monochrome layer → hand-drawn fallback glyph → letter mark)
- [x] Swipe-up sheet on home (follows the finger; Back, swipe down or a tap on the dim closes it; no clash with home's touches or the gesture bar)
- [x] Launch through the block gate; blocked apps look quieter
- [x] Settings › Shortcuts: add, remove, reorder; long-press in All apps to add or remove
- [x] Empty state with a hint
- [x] Docs (DESIGN.md, implementation.md, README) and licences
- [x] What's new entry with screenshot
- [x] Verify on own emulator; run validations

## Summary of Changes

- **Swipe up on home** (`ShortcutSheet`): the sheet rises with the finger, settles open past a third or on a flick, and closes with Back (overlay-priority callback), a swipe down or a tap on the dim. The swipe is watched from `MainActivity.dispatchTouchEvent`. It takes the touch only after a clear upward move, then cancels home's views, so the pebble, the long-press for Settings and the water behave as before. It ignores touches that start in the system gesture insets, and while home is listening or sending. Screen readers get a "Shortcuts" action on home.
- **Store** (`Shortcuts`): ordered launcher components in prefs `shortcuts`, max 8, starts empty, matches by package when an update renames the activity.
- **Icons** (`AppIcons`): the app's monochrome layer, scaled and tinted in the accent. Otherwise a hand-drawn `ic_app_*` glyph (11 new, from `scripts/ink-icons.py`, chosen by package, name words or `ApplicationInfo.category`), otherwise a casual letter mark. I drew the fallback glyphs myself in Still's own wobble style instead of bundling Lucide or Tabler, as DESIGN.md asks for no stock icon sets, so there is nothing to license.
- **Launch** goes through `MainActivity.launch` → `Blocks.gate`. An app that is locked right now looks quieter (paler pebble, soft ink).
- **Settings › Home › Shortcuts** (`ShortcutsPage`): Remove links, hold-and-drag reorder via `Reorder`, and a searchable list of apps to add from. Holding an app in All apps now opens a dialog to add it to or remove it from shortcuts, with App info as the other button. Holding a shortcut in the sheet opens the settings page.
- MainActivity changes are small (31 lines): the field and host, `dispatchTouchEvent`, `attach` in `home()`, the Back mapping, the Settings row, `shortcutsPage()` and `appMenu()`.
- Docs: DESIGN.md (Shortcuts component, iconography), docs/implementation.md (Shortcuts section), README home bullet. What's new entry `0.9.3-shortcuts` with `shortcuts.jpg`.
- Verified on Still_i9ua emulator (API 36): empty state, adding via settings, reorder persisted, the full state in Settings, sheet open and launching Maps, Back, swipe down, tap on the dim, a short swipe staying closed, a swipe from the gesture bar ignored, pebble tap and long-press unaffected, a blocked YouTube drawn quieter and opening its block screen, dark mode, animations off, and the All apps long-press when the list is full.
- Not tested: a real phone, TalkBack, and WhatsApp itself (not on the emulator; it ships a monochrome layer).
