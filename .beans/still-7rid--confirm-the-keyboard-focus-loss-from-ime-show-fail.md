---
# still-7rid
title: Confirm the keyboard focus loss from ime_show_failed diagnostics
status: todo
type: task
priority: normal
created_at: 2026-11-21T21:01:36Z
updated_at: 2026-11-21T21:01:36Z
---

Follow-up to the keyboard-stops-showing bug (still-92nx). 0.10.2 logs ime_show_failed (window focused/unfocused, field served/not) and ime_show_recovered (after fallback / after refocus). When Pedro's phone sends these, check whether the window was unfocused and whether moveTaskToFront brought the keyboard back; if it didn't, find what holds input focus (dumpsys window mCurrentFocus / mFocusedApp at that moment) and whether it happens in other apps too.
