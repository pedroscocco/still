---
# still-vi0x
title: Suggested habits from how I actually use the phone
status: draft
type: feature
tags:
    - idea
created_at: 2026-11-18T20:43:35Z
updated_at: 2026-11-18T20:43:35Z
parent: still-g40s
---

Pedro's idea (2026-11-18): Still notices patterns (e.g. lots of time in a game or YouTube), asks what he wants to achieve, and suggests habits/blocks to match.

Open question for Pedro before building: how granular should Still look?
- Today: per-app foreground minutes (UsageStats) and, only while a site block exists, the browser address bar. Nothing is stored beyond daily app minutes.
- Possible next layer: what's playing (title/channel from media sessions via notification-listener access) covering the YouTube app and YouTube in the browser; YouTube URLs give video ids, and the companion can look up title/channel (oEmbed) or category (Data API key).
- Heavier: reading on-screen text in apps via accessibility (works, but invasive and brittle).

Keep everything on the phone/companion; the assistant sees summaries, not raw history.
