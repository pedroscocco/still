---
# still-cx0r
title: 'Habits first: fixes from the release review'
status: in-progress
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T12:31:52Z
updated_at: 2026-11-18T12:32:22Z
parent: still-v7dn
---

From Fable's pre-release review of phase 1.
- [ ] Pebble stays on for existing users (DictateService onServiceConnected default; turnOnForBlocks checks ENABLED_ACCESSIBILITY_SERVICES)
- [ ] Home/onNewIntent dismisses the launcher's block screen; no surprise self-open after leaving
- [ ] BlockActivity refreshes on resume and forwards permission results to habit sources
- [ ] Don't cover a blocked app during a phone call (ringing / in call)
- [ ] Lock confirmation + What's new honest about the accessibility switch and the phone clock
- [ ] Day-open blocks re-lock at the day change even while the app stays open
- [ ] BlocksPage app names off the main thread; fix gate comment
