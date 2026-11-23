---
# still-pzlx
title: 'Notification filter: hold non-urgent notifications and summarise them'
status: todo
type: feature
priority: normal
tags:
    - idea
created_at: 2026-11-14T23:35:52Z
updated_at: 2026-11-23T09:07:03Z
parent: still-g40s
---

Pedro's idea (2026-11-14). Still takes over all notifications, so the phone stops showing them directly.

- The assistant reads every notification and decides whether it's urgent.
- Urgent ones come through right away; the rest are held.
- Held ones are delivered as a summary when enough pile up, at a time that suits, or on a schedule the user sets (e.g. every 30 minutes): "Three people messaged you on WhatsApp, nothing urgent. A few emails, nothing urgent."
- The user can set which people or apps always notify and which never do.

Why: it removes the pressure to keep checking the phone in case someone is trying to reach you.

Likely needs Android notification-listener access; nothing implemented yet.
