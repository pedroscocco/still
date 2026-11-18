---
# still-ngz7
title: 'Blocks: also catch blocked apps opened from notifications or recents'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T12:10:18Z
parent: still-v7dn
blocked_by:
    - still-otxa
---

- [x] Use the accessibility service Still already has (dictate-anywhere) to notice a blocked app coming to the front and show the block screen
- [x] Never act on other apps beyond covering them; no free-text interpretation
- [x] Works when the accessibility service is off: launcher gate still applies; say so in settings

## Summary of Changes

- **BlockWatch** (new): DictateService hands it every event. A set lookup on the event's package (`Blocks.blockedPackages()`, a new cached snapshot) skips everything except blocked apps. For those it checks the app is the active window (by root package name) and `isLockedNow`, then starts **BlockActivity**. It also watches a running timed unlock: a Handler callback at `unlockEndsAt`, rechecked on screen-on and on events, covers the app again if it's still in front. There's a "A minute left." toast a minute before. It reads package names only and never acts on other apps.
- **BlockActivity** (new): hosts BlockScreen in its own task (separate affinity, excluded from recents, NEW_TASK|CLEAR_TASK). Back or the Back link goes home; once the app opens it just finishes.
- **Gate**: the block screen shows at once. "Checking today’s habits…" breathes under the sentence while sources refresh, but only when an automatic habit is still open.
- **Bug**: typing an exact app name now remembers the action only if the app really opens. Back from its block screen no longer gives "Opened X. Not what you wanted?".
- **Never blocked**: `BlockWatch.never` covers Still, Settings, phone/dialers, emergency, system UI and keyboards. The picker doesn't offer them, and the gate and watch ignore them.
- **Settings**: Blocked apps shows one line plus "Catch them everywhere" while the service is off. The pebble now has its own pref (`dictatePebble`, default on). Turning the service on from Blocks leaves the pebble off. The Dictation panel offers Turn on/Turn off for the pebble alone when the service stays on for blocks.
- The service label is now "Still", with an honest description of both uses. Docs, PRODUCT, DESIGN and the What's new point are updated, and there's a BlocksTest for `blockedPackages`.
- Small additive Blocks.java changes only: `blockedPackages()` and the gate. The lock logic is untouched.

Tested on emulator (Pixel 9a API 36): `am start`, recents, notification (Clock timer) all covered; Back → home; ticking a habit on the cover leaves you in the app; 2-min timed unlock re-covered Chrome at its end; Blocked apps line shows/hides with the service; turning on from Blocks left the pebble off; turning the pebble on afterwards, dictation into Contacts search worked with the service on. Not seen: the one-minute toast (no screenshot at that moment), the "Checking…" line (test habits were manual), a real Pixel/Android 16.
