---
# still-otxa
title: 'Blocks: chosen apps stay locked until habits are done, with a calm block screen'
status: completed
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:53:17Z
parent: still-v7dn
blocked_by:
    - still-o30g
---

- [x] Block model: apps, which habits, rule (one / all / any N of M), unlock style (lift for the day, or timed unlocks of N minutes banked per finished habit)
- [x] Launching a blocked app from Still shows the block screen instead
- [x] Block screen in Still's ink style: what's left (e.g. 3,200 steps to go), 'Use 1 unlock' when one is banked
- [x] Timed unlock countdown; app re-locks when it runs out
- [x] Block settings: create / edit / delete


Review notes: banked unlocks live in Blocks, keyed by day + block + habit, granted once (never on done/undone flips). Use Habits.today(). Never call Habits while holding Blocks' own lock. Refuse a 'time in app X' habit gating a block that contains X. Deleted habit = not required. Use Habits.refresh(whenDone) before deciding on the block screen.

## Summary of Changes

- `Block` / `Blocks`: the model and store (prefs `blocks`). DAY blocks open for the rest of the day once the rule (one / all / N of M) is met; TIMED blocks never open for the day and bank one N-minute unlock per finished habit, once per habit per day (keyed by `Habits.today()`, block and habit id; never on done/undone flips). Deleted and self-defeating ("time in app X" gating X) habits don't count; saving a self-defeating one is refused. An app belongs to one block. Reconciles on `habitsChanged` and before every answer; never calls Habits while holding its own lock. Unlock ends are wall-clock, so they survive restarts.
- API for later tasks: `Blocks.gate(activity, pkg, launch)`, `isLockedNow(pkg)`, `unlockEndsAt(pkg)`, `status(pkg)`, `useUnlock(pkg)`; commitment-lock hook `heldByLock(block)` (via `HabitLocks.held`), with `save` refusing easier edits and `delete` refusing while held (`Blocks.LOCKED`).
- `BlockScreen`: full-screen paper dialog with the app name, what's left per habit (manual ones tick in place, then the app opens), "Use 1 unlock (N min)", Back.
- `BlocksPage`: list and add/edit (apps from the launcher list, habits, how it opens, rule). Reached from Habits › Blocked apps and Settings › Home.
- MainActivity (additive): launches from the app list, suggestions, exact app names and assistant actions go through `Blocks.gate`; two pages and back routing. HabitsPage: an overload adding a "Blocked apps" link.
- Tests: `BlocksTest` (13): rules, day lift, new day, banking once per habit, expiry and restart, deleted and self-defeating habits, app uniqueness, edits, lock hook.
- Docs: implementation.md#blocks, DESIGN.md Block screen, PRODUCT.md; What's new `0.8.0-blocks` with `blocks.jpg`.
- Shared-code note: HabitsPage gained an additive `today(..., Runnable blocks)` overload.
- Not covered (for the accessibility task): apps opened outside Still, and covering an app when its unlock runs out.
