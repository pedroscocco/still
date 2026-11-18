---
# still-cx0r
title: 'Habits first: fixes from the release review'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T12:31:52Z
updated_at: 2026-11-18T12:52:10Z
parent: still-v7dn
---

From Fable's pre-release review of phase 1.
- [x] Pebble stays on for existing users (DictateService onServiceConnected default; turnOnForBlocks checks ENABLED_ACCESSIBILITY_SERVICES)
- [x] Home/onNewIntent dismisses the launcher's block screen; no surprise self-open after leaving
- [x] BlockActivity refreshes on resume and forwards permission results to habit sources
- [x] Don't cover a blocked app during a phone call (ringing / in call)
- [x] Lock confirmation + What's new honest about the accessibility switch and the phone clock
- [x] Day-open blocks re-lock at the day change even while the app stays open
- [x] BlocksPage app names off the main thread; fix gate comment

## Summary of Changes

- **Pebble stays on.** `DictateService.onServiceConnected` records `dictatePebble=true` when no choice is stored (`choosePebbleOnConnect`); `turnOnForBlocks` reads Android's switch (`Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, `switchedOn`/`listed`) instead of the bound list.
- **Home puts the block screen away.** `Blocks.gate` returns the `BlockScreen` it shows; MainActivity keeps it and dismisses it in `onNewIntent` (Home) and `onStop`, except while a habit's access screen opened from a row is up (Health Connect, usage access), which returns to it.
- **Cover.** `BlockActivity` refreshes habit sources in `onResume` (not just `onCreate`), and forwards `onRequestPermissionsResult` / `onActivityResult` to `HabitSources.all()`.
- **Calls.** `BlockWatch.inCall` (`AudioManager.getMode()`: ringtone, in call, in communication, call screening, redirect modes; no permission). Nothing is covered during a call, the launcher gate lets apps open, and an `OnModeChangedListener` re-checks the app in front when the call ends. `BlockWatch.decide` holds the choice.
- **Day change.** `BlockWatch` listens to Habits; on `habitsChanged` with a new `today()` it re-checks the app in front (`new_day`). Screen-on also calls `Habits.checkDay()`.
- **Lock wording.** The confirmation says Still has no way to end it early, but turning off its accessibility switch or changing the clock can get around it, and warns when the switch is off. What's new `0.8.0-commitment-lock` point updated.
- **Small.** `BlocksPage` takes MainActivity's cached app list for names and the picker (loads only if the cache is empty); `Blocks.gate` comment rewritten.
- Tests: `DictateServiceTest` (switch list parsing, pebble default on connect), `BlockWatchTest` (cover/none/watch decisions, calls, day change). Docs updated (Dictate anywhere, Blocks).
- Emulator (Still_cx0r, API 36): upgrade from main with service on and no pref → `dictatePebble=true`, still true after "Catch them everywhere"; Home and leaving Still dismiss the launcher's block screen; cover refreshes on return from usage access; ringing call → no cover, hang-up → `call_ended` cover; date moved past midnight with the app in front → `new_day` cover; lock confirmation text. Not reproduced: the exact "on but not bound" window (couldn't force it on the emulator; covered by the on-connect default and unit tests). Health Connect steps from `HealthTestWriter` read as 0 on this emulator, so the cover refresh was tested with a time-in-app habit.
