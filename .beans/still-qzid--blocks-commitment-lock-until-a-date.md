---
# still-qzid
title: 'Blocks: commitment lock until a date'
status: in-progress
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:56:59Z
parent: still-v7dn
blocked_by:
    - still-otxa
---

- [ ] Lock a block for a day / week / custom date
- [ ] While locked: can't remove apps, lower goals, delete habits it uses, or turn it off
- [ ] Clear wording so it's never surprising


Review notes: store habit targets at lock time; HabitLocks.heldByLock returns that floor (a typo raising a target must not trap Pedro). Decide what happens when the phone's clock or time zone is changed during a lock.
