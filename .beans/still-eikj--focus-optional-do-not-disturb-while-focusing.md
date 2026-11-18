---
# still-eikj
title: 'Focus: optional Do Not Disturb while focusing'
status: todo
type: task
tags:
    - phase-2
created_at: 2026-11-18T13:04:44Z
updated_at: 2026-11-18T13:04:44Z
parent: still-v7dn
---

Follow-up from the focus timer (still-528o). An optional toggle on the focus view to turn on Do Not Disturb (priority only) for the session and restore the previous mode at the end. Needs Do Not Disturb access (ACCESS_NOTIFICATION_POLICY), which the person grants in Settings › Notifications › Do Not Disturb access; ask through a short calm dialog like usage access. Restore on stop, completion and a settled session after a restart; never leave DND on if Still is killed. Skipped in the first version: the permission is a special-access settings screen, and restoring safely across restarts needs care.
