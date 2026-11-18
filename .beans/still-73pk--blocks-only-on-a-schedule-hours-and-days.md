---
# still-73pk
title: 'Blocks: only on a schedule (hours and days)'
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T13:17:58Z
parent: still-v7dn
blocked_by:
    - still-ti34
---

- [x] Block applies only in chosen time windows
- [x] Windows on chosen weekdays, crossing midnight (belong to the day they start), all day, "until 12:00"
- [x] Evaluated on the wall clock (DST-safe), unit-tested incl. spring gap / autumn repeat
- [x] Narrower hours count as loosening under a commitment lock (minute-of-week comparison)
- [x] BlockWatch re-checks the app in front at the next hours edge
- [x] Calm line: "Weekdays 9–18", "Every day until 12:00"
- [x] Emulator: weekdays 9–12 block; Calendar opened at 13:05, blocked at 10:00

## Summary of Changes

Shared work for still-73pk, still-14n2 and still-e757: one `BlockWhen` model on `Block.when` (hours, places, devices, combined with AND), evaluated in one place (`Blocks.status`), so the launcher gate, the block screen and BlockWatch all obey it. Unsure (no fix, no permission) counts as applying. Lock snapshot carries `when`; `BlockWhen.loosens` refuses anything that applies less often. UI: "When it applies" panel on the block edit page (`BlockWhenForm`), a mono line on the block list and block screen. Docs: docs/implementation.md (Blocks › When it applies), DESIGN.md. What's new: 0.9.0-block-when with block-when.jpg. Validation: assembleDebug, lintDebug, testDebugUnitTest (79 tests) and backend tests (16) pass. MainActivity: one line forwarding permission results to `BlockWhenForm.permissionResult`.

Hours tested end to end on emulator Still_73pk (port 5556).
