---
# still-qzid
title: 'Blocks: commitment lock until a date'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T12:14:12Z
parent: still-v7dn
blocked_by:
    - still-otxa
---

- [x] Lock a block for a day / week / custom date
- [x] While locked: can't remove apps, lower goals, delete habits it uses, or turn it off
- [x] Clear wording so it's never surprising


Review notes: store habit targets at lock time; HabitLocks.heldByLock returns that floor (a typo raising a target must not trap Pedro). Decide what happens when the phone's clock or time zone is changed during a lock.

## Summary of Changes

- `BlockLock` (new): lock until the end of a local day, with a snapshot of the block and each habit's target/kind/app, and start wall time + `elapsedRealtime` + boot count. Stored under `locks` in the `blocks` prefs.
- `Blocks`: `lockUntil`, `lockOf`, `holdFor`; `heldByLock` is now "this block is locked". `save` compares with the snapshot via `Block.loosens` (a specific reason each); `delete` is refused. Ended locks are pruned.
- `Block.loosens`/`easier`: apps or habits removed, any style change, fewer of the old habits needed (an added habit under "any one"/"some" could stand in), and for TIMED an added habit (extra unlock) or longer minutes. Deviation from the brief: adding a habit is allowed only where it tightens (DAY with the need raised to match, or "all"); elsewhere it's a loophole and is refused with a reason.
- `HabitLocks.held` answers from the snapshot floor (target at lock time; raise-by-typo can be lowered back). `Hold` gained `until`. HabitsPage marks other kinds "Held", greys the app, and says the floor.
- BlocksPage: Lock panel (end of today / week / month / pick a date), calm confirmation listing what's held, "Locked until Wed 25 Nov" on the edit page and the list, Held markers, picker keeps held apps, Delete disabled. Moved date shows "…ends in real time (the phone's date moved)".
- Clock: in force while `today() <= until`, or in the same boot until the real time left at lock time has passed. After a reboot only the date counts.
- Tests: `BlockLockTest` (13): every refusal, tightening, snapshot floor, stand-in habits, TIMED, midnight expiry, date jump in boot, reboot fallback, date-only clock, restart, extend-only, date limits, JSON round trip, unreadable lock.
- Docs (implementation.md Blocks + Habits, DESIGN.md), What's new `0.8.0-commitment-lock` with `commitment-lock.jpg`.
- Not done: Clear storage / uninstall still remove a lock (a `manageSpaceActivity` greys Clear storage out permanently on Android 16, so it was dropped). Follow-up bean filed.
