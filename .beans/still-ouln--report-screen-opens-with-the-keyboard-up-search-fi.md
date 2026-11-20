---
# still-ouln
title: Report screen opens with the keyboard up; search fields get a search icon
status: completed
type: bug
priority: normal
created_at: 2026-11-20T11:45:21Z
updated_at: 2026-11-20T11:58:17Z
---

Phone reports 276ab823-5a2f-4a87-9d34-977c82839c18 (open the keyboard by default on the report page) and face2f64-5df5-4c29-81b5-5b53971341c0 (Shortcuts › Add an app › 'Find an app' field needs a search icon; couldn't tell it was an input box). Apply the search-field look to every app-search field, not just Shortcuts.

## Checklist

- [x] Report page: focus the note and raise the keyboard once the window has focus
- [x] Keyboard stays down while marking the screenshot and while dictating; returns on Done
- [x] ic_search magnifier from scripts/ink-icons.py
- [x] Shared Ink.search helper (magnifier + 1dp rule edge); used by Shortcuts and All apps
- [x] Smoke test asserts the keyboard states
- [x] What's new entry (0.9.4) with screenshot
- [x] DESIGN.md and docs/implementation.md updated
- [x] Validations run

## Summary of Changes

- `ReportDialog`: the soft-input state is no longer forced hidden. The first time the window gains focus, `showKeyboard()` focuses the note and calls `WindowInsetsController.show(ime())` (diagnostics `report_keyboard`). It skips this while the screenshot is open for marking or dictation is running, so opening through the debug dictation hook keeps the keyboard down. Folding the markup back (Done/Back) raises it again. I left out `STATE_VISIBLE` on purpose so the window manager can't raise the keyboard over dictation.
- New `ic_search` ink icon. New `Ink.search(hint)`: a wash field with the accent magnifier at its start, a 1dp rule edge, a single line, no suggestions, and the IME Search action. Used for "Find an app" in Settings › Shortcuts and in All apps, the only two search fields in the app.
- The block and habit app pickers are system dialog lists with no search field, so they had nothing to restyle. Adding search to them is in a new follow-up bean.
- `scripts/smoke-report.py` now checks that the keyboard is up on open, down while marking, and back after Done.
- Verified on Still_ouln_Pixel_9a_API_36 (emulator-5556): opening with a shake or with Settings › Report a problem shows the keyboard, and the debug dictation hook keeps it down throughout.
