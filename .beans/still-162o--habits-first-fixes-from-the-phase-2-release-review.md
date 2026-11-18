---
# still-162o
title: 'Habits first: fixes from the phase 2 release review'
status: in-progress
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T13:55:02Z
updated_at: 2026-11-18T13:55:55Z
parent: still-v7dn
---

From Fable's pre-release review of phase 2.
- [ ] Blocked site: Back on the cover opens a blank tab in that browser instead of going home (browser stays usable)
- [ ] Place block: no main-thread spin when location is off; throttle fix attempts; unregister listeners when host stops
- [ ] Refuse a site that's a subdomain/parent of a site in another block
- [ ] Lock confirmation warns when a tag or Mac-companion habit could strand the block
- [ ] Address-bar reads back off to ~1 s
- [ ] Widget updatePeriodMillis 0
- [ ] Ninth place/device doesn't crash the edit page
- [ ] Companion: null-prototype store for script values; cap future days
- [ ] Lock summary copy for a tag-only block
