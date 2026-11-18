---
# still-162o
title: 'Habits first: fixes from the phase 2 release review'
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T13:55:02Z
updated_at: 2026-11-18T14:03:37Z
parent: still-v7dn
---

From Fable's pre-release review of phase 2.
- [x] Blocked site: Back on the cover opens a blank tab in that browser instead of going home (browser stays usable)
- [x] Place block: no main-thread spin when location is off; throttle fix attempts; unregister listeners when host stops
- [x] Refuse a site that's a subdomain/parent of a site in another block
- [x] Lock confirmation warns when a tag or Mac-companion habit could strand the block
- [x] Address-bar reads back off to ~1 s
- [x] Widget updatePeriodMillis 0
- [x] Ninth place/device doesn't crash the edit page
- [x] Companion: null-prototype store for script values; cap future days
- [x] Lock summary copy for a tag-only block

## Summary of Changes

- **Site cover Back**: `BlockWatch` remembers which supported browser showed the site and passes it to `BlockActivity`; Back (key or link) on a site cover opens `about:blank` in that browser (new tab) instead of going home, falling back to home if unhandled. Verified in Chrome on the emulator: Back lands on about:blank, reopening Chrome shows about:blank (no cover), a new address loads, and m.youtube.com is still covered.
- **Location spin**: `Surroundings.locate` no longer calls `changed()` when no provider is on; `location()` starts a new try only 30 s (`RETRY_MS`) after the last one ended. `BlockScreen` listens (habits, surroundings, tag reader) only while its host is in view: `hostStopped()` from `BlockActivity.onStop` and from `MainActivity.onStop` when kept for an access screen; `returned()` resumes. Emulator, location off, place+site block cover up: 1 CPU tick in 10 s.
- **Site overlap**: `Blocks.save` refuses a site that equals, is under, or is a parent of a site in another block (`Sites.clash`, showable reason). Tests in `SitesTest`.
- **Lock confirmation**: `BlocksPage.lockRisks` adds a calm line for a tag (stays shut / only habits open it) and for GitHub/script habits (need the Mac reachable). Tag-only copy fixed ("It keeps needing its tag…"; the tag is listed with habits). Tests in `BlockTagTest`.
- **Address-bar reads**: at least 1 s apart after a read (`BlockWatch.siteDelay`, tested).
- **Widget**: `updatePeriodMillis` 0.
- **Edit page**: a ninth place/device (or any place/device limit) shows a toast instead of crashing (`BlockWhenForm.put`).
- **Companion**: `HabitValues` uses null-prototype objects throughout (and validates what it loads); `POST /v1/habits/value` refuses days more than one day after the Mac's today. Backend tests added.
- Docs (Habits widget, Surroundings, Lock, Websites, companion API) and the `0.9.0-block-sites` What's new entry updated.

Validation: `assembleDebug lintDebug testDebugUnitTest` pass (128 unit tests, 0 failures; lint 0 errors, 26 pre-existing warnings, none in changed lines); `node --test backend/test/*.test.mjs` 25/25. Not tested on a device: Brave/Firefox/Edge/Samsung handling of about:blank (only Chrome on the emulator); the ninth-place toast was not exercised in the UI.
