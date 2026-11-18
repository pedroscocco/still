---
# still-apzc
title: 'Habits: reorder habits on the Habits page'
status: completed
type: task
priority: normal
created_at: 2026-11-18T11:16:17Z
updated_at: 2026-11-18T13:32:19Z
parent: still-v7dn
---

Habits.move(id, to) exists and persists order (still-o30g) but nothing in the UI calls it yet. Add a calm way to reorder on the Habits page (e.g. drag by the mark, or Move up/down on the edit page). Small; not needed for blocks.

- [x] Hold and drag a habit on the Habits page to move it
- [x] A long-press without moving still opens the edit page
- [x] Screen readers: "Move up" / "Move down" actions
- [x] Checked on the emulator: drag persists the order, and the history and widget follow it

## Summary of Changes

- New `Reorder` helper: a long-press lifts the row (scale 1.02 and a 6dp ink-tinted shadow) and dragging slides it past its neighbours, which settle into the gap. Releasing calls `Habits.move` and gives a CONFIRM haptic. A long-press released in place does the row's own long-press, which opens the edit page. Keyboard and screen-reader long-clicks go straight to edit. The row's existing accessibility delegate is wrapped, not replaced.
