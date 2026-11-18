---
# still-otxa
title: 'Blocks: chosen apps stay locked until habits are done, with a calm block screen'
status: in-progress
type: task
priority: normal
tags:
    - phase-1
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T11:32:41Z
parent: still-v7dn
blocked_by:
    - still-o30g
---

- [ ] Block model: apps, which habits, rule (one / all / any N of M), unlock style (lift for the day, or timed unlocks of N minutes banked per finished habit)
- [ ] Launching a blocked app from Still shows the block screen instead
- [ ] Block screen in Still's ink style: what's left (e.g. 3,200 steps to go), 'Use 1 unlock' when one is banked
- [ ] Timed unlock countdown; app re-locks when it runs out
- [ ] Block settings: create / edit / delete


Review notes: banked unlocks live in Blocks, keyed by day + block + habit, granted once (never on done/undone flips). Use Habits.today(). Never call Habits while holding Blocks' own lock. Refuse a 'time in app X' habit gating a block that contains X. Deleted habit = not required. Use Habits.refresh(whenDone) before deciding on the block screen.
