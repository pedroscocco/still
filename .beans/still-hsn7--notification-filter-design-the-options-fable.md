---
# still-hsn7
title: 'Notification filter: design the options (Fable)'
status: completed
type: task
priority: normal
created_at: 2026-11-23T09:07:03Z
updated_at: 2026-11-23T09:13:48Z
parent: still-pzlx
---

From report 7e848d51. Ideas and UX for a pre-filter and summary of notifications: only notify when I need to act, group messages, summaries. Design doc with options, privacy (what goes to the model), and a recommended first experiment.

- [x] Design doc in docs/notes
- [x] Recommended first experiment

## Summary of Changes

- Wrote [docs/notes/2026-11-23-notification-filter.md](../docs/notes/2026-11-23-notification-filter.md): what Android allows (reading, removing, snoozing, Do Not Disturb modes, Android 13–16 and Pixel notes, what must never be held), ideas from rules-only to "Quiet until it needs you", privacy, UX in words, risks, and a recommended first experiment with a build checklist. No app code.
- Main finding: a notification listener learns of a notification as the phone buzzes, not before, so holding the buzz needs a Still-owned Do Not Disturb mode plus Still's own break-through alert. That is the second step.
- Recommended first experiment: Catch-up, read-only (a home line and a sorted page; nothing silenced or removed). Created as a bean under the same parent.
- The new bean is type `task`, not `feature`: beans refuses a feature whose parent is a feature (still-pzlx).
- Unverified platform claims are marked "check on the phone" in the note (snooze details, the listener hint and banners, restricted-settings carry-over, policy access via the listener, which Pixel Pedro has).
