---
# still-rira
title: 'Settings: choose Light, Dark or System theme'
status: completed
type: feature
priority: normal
created_at: 2026-11-18T18:54:37Z
updated_at: 2026-11-18T18:55:18Z
---

Phone report 36b1f8d7-6e58-47a7-8a7b-a86bf638c827 (0.9.1).
- [x] Settings row: Theme — Light / Dark / System (default System)
- [x] Applies everywhere Still draws (home, pages, block screen/cover, focus view, dialogs, pebble, widget if feasible)
- [x] What's new entry crediting the report

## Summary of Changes

- New `Appearance` decides the theme: Light, Dark or System (default, as before), saved in the `still` prefs (`theme`) and handed to Android with `UiModeManager.setApplicationNightMode` (framework, no new dependency, no permission). Android persists it and recreates Still's visible activities at once, so MainActivity and its pages, BlockActivity and the block screen, FocusActivity, HealthRationaleActivity, the What's new card and Ink dialogs all read the chosen `values(-night)` colours and bar-icon contrast from the theme. `StillApp` re-applies it at start.
- Settings › Theme: a segmented Light / Dark / System control (the report dialog's, on a paper track). After the recreate Still stays in Settings at the same scroll position.
- Pebble (`DictateService`): day print on Light and System (as before, it sits on other apps), night print on Dark; restyles when the setting changes (a pebble on screen keeps its print until it hides).
- Widget (`HabitWidget`): the ground, squares and check are now tinted with day/night colour pairs like the text. On System the pair is day/night, so it follows the launcher; on Light or Dark it's that print twice, so it keeps Still's choice whatever the launcher's mode. It redraws on change.
- Toasts are system-drawn (Android 11+), so they follow the system, not Still.
- Small, additive change to MainActivity (Settings section, onSaveInstanceState); nothing touched in `Ink.WaterLine` or home.
- Checked on emulator (Android 16): with the system light, Dark restyled Settings at once (light bar icons), home, Habits, the Clock block cover and the pebble in Contacts; with the system dark, Light did the reverse (home, Habits, What's new card, block cover, dark bar icons). Switching to System turned the running pebble back to the day print. Widget RemoteViews applied without error in both prints (inflated in-app via a temporary debug hook, not committed). Not checked: FocusActivity and HealthRationaleActivity on screen, and the widget on a real third-party launcher in the opposite mode.
