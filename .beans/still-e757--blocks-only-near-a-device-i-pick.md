---
# still-e757
title: 'Blocks: only near a device I pick'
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

- [x] Bluetooth device connected turns a block on (or only while it isn't connected)
- [x] Paired devices picker, BLUETOOTH_CONNECT only, no scanning
- [x] Connected = profile proxies (A2DP, headset, LE audio, hearing aid), GATT, or ACL connect since Still started
- [x] BlockWatch re-checks the app in front when a device connects/disconnects
- [x] Lock: adding a device condition, switching modes, removing an "IN" device, adding an "OUT" device are refused
- [x] Unit tests for evaluation and loosening

## Summary of Changes

Shared work for still-73pk, still-14n2 and still-e757: one `BlockWhen` model on `Block.when` (hours, places, devices, combined with AND), evaluated in one place (`Blocks.status`), so the launcher gate, the block screen and BlockWatch all obey it. Unsure (no fix, no permission) counts as applying. Lock snapshot carries `when`; `BlockWhen.loosens` refuses anything that applies less often. UI: "When it applies" panel on the block edit page (`BlockWhenForm`), a mono line on the block list and block screen. Docs: docs/implementation.md (Blocks › When it applies), DESIGN.md. What's new: 0.9.0-block-when with block-when.jpg. Validation: assembleDebug, lintDebug, testDebugUnitTest (79 tests) and backend tests (16) pass. MainActivity: one line forwarding permission results to `BlockWhenForm.permissionResult`.

Bluetooth is unit-tested only: the emulator has no Bluetooth. A watch that connects only through its own app's link may be seen only after it reconnects while Still runs.
