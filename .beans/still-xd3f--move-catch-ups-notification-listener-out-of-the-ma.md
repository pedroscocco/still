---
# still-xd3f
title: Move Catch-up's notification listener out of the main manifest
status: todo
type: task
created_at: 2026-11-30T11:42:26Z
updated_at: 2026-11-30T11:42:26Z
parent: still-0gdm
---

A declared NotificationListenerService counts as high-risk for sideloaded apps in Play Protect even while disabled. If Catch-up doesn't graduate, remove it or move it into a separate tools app. See docs/notes/2026-11-30-why-banks-flag-still.md, proposal 5.
