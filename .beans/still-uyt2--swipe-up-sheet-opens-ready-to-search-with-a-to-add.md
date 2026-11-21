---
# still-uyt2
title: Swipe-up sheet opens ready to search, with a + to add shortcuts
status: completed
type: feature
priority: normal
created_at: 2026-11-21T09:50:46Z
updated_at: 2026-11-21T10:12:18Z
---

Phone report a3e3eddb-cf06-4251-9cbd-c34c63378915 (0.9.5). When swiping up, the Find an app field should be focused with the keyboard open. Also a + tile to add a shortcut, or press-and-hold somewhere in the sheet to add.

## Checklist

- [x] Focus Find an app and show the keyboard as the sheet settles; sheet rides the keyboard frame by frame
- [x] Every way of closing hides the keyboard; Back order checked
- [x] + tile after the last shortcut while fewer than 8
- [x] In-sheet add mode (+, long-press on empty space, empty-state pill)
- [x] Long-press a search result: Add to / Remove from shortcuts
- [x] Long-press a shortcut: Remove, or Reorder in Settings
- [x] Verified on emulator (light and dark, limit of 8, one-tap open with keyboard up)
- [x] What's new entry 0.9.6 with screenshot, DESIGN.md and docs
- [x] Validations

## Summary of Changes

- `ShortcutSheet`: when the sheet settles, Find an app takes focus and the keyboard is shown (once per opening). A `WindowInsetsAnimation.Callback` moves the sheet's bottom padding with the keyboard every frame, so it rises smoothly with no jump. While the sheet closes, the padding stays fixed so sheet and keyboard leave together. Every way of closing hides the keyboard. On API 36 one Back closes both, because the sheet's overlay callback gets Back even while the IME is up. In add mode, Back first leaves add mode.
- The + tile is an outlined pebble with the new hand-drawn `ic_plus` (in `scripts/ink-icons.py`) and "Add" under it. It shows while there are fewer than 8 shortcuts. Picking happens in the sheet itself, not on ShortcutsPage. The +, a long-press on the sheet's empty space, or the empty state's "Add a shortcut" pill switches the field to "Find an app to add", with a hint line and Cancel. Results leave out existing shortcuts; with no text it lists recently opened apps. A tap or Go adds the app and returns to normal mode.
- Long-pressing a search result offers Add to / Remove from shortcuts. Long-pressing a shortcut offers Remove (done in the sheet) or Reorder (opens Settings › Shortcuts).
- Diagnostics: `shortcuts_find` now fires on the first typed text, not on focus. New: `shortcuts_add_mode` (plus/hold/empty).
- What's new 0.9.6 entry with `shortcuts-ready-to-search.jpg`; DESIGN.md and docs/implementation.md updated. MainActivity is unchanged.
