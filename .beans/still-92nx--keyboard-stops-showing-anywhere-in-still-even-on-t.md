---
# still-92nx
title: Keyboard stops showing anywhere in Still, even on the report page
status: in-progress
type: bug
priority: high
created_at: 2026-11-21T20:36:19Z
updated_at: 2026-11-21T20:36:50Z
---

Phone report 36c604f6-f06b-4445-86f9-eadaf276a314 (0.10.1, SwiftKey). Evidence from the phone's dumpsys input_method ImeTracker (read-only): at 20:32:46 Still's TYPE_SHOW failed (SHOW_SOFT_INPUT PHASE_CLIENT_VIEW_SERVED), then a TYPE_HIDE from Still via HIDE_SOFT_INPUT_BY_INSETS_API sat at PHASE_CLIENT_REPORT_REQUESTED_VISIBLE_TYPES and timed out after 10006 ms; also SHOW_SOFT_INPUT_BY_INSETS_API aborted (PHASE_SERVER_ABORT_SHOW_IME_POST_LAYOUT). Report page opened with no report_keyboard event. Suspects: controlled IME insets animations added in 0.9.7 (shortcut sheet riding the keyboard) and the report thumbnail expand (0.9.8) leaving the window's requested IME visibility stuck hidden.
