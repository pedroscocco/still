---
# still-mo6t
title: 'Report inbox alert: tell the coordinator chat when a phone report arrives'
status: todo
type: feature
created_at: 2026-11-15T12:40:41Z
updated_at: 2026-11-15T12:40:41Z
---

Copy Cutline's report heartbeat (launchd every 5 min, POST new report ids once to a T3 webhook bound to the coordinator thread; re-send if still new after an hour). Webhook URL in .local/reports-webhook-url (secret).
