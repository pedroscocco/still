---
# still-le1d
title: 'Assistant composer: send button when typing, and a clean slate after an action'
status: completed
type: bug
priority: normal
tags:
    - report
created_at: 2026-11-15T12:58:05Z
updated_at: 2026-11-15T15:30:28Z
---

Phone reports e03e1241-5dee-4960-9d83-b85905aaf590 and 1db0abd8-d18c-4502-8b30-a78b948d89c1 (requests, 0.4.1, assistant screen).


## Checklist
- [x] Mic button becomes a send button while the composer has text
- [x] Coming back within 30 s of an action shows the request with Try something else / Clear
- [x] Coming back later lands on a clean home/composer
- [x] Docs, smoke test, What's new entry


## Summary of Changes
- The round composer button shows Dictate when empty and Send (filled, arrow) once there is text; tapping it sends.
- After an action (model tool call or exact app name), Still remembers the request. Back in view within 30 s (`MainActivity.RETURN_WINDOW_MS`) shows the request in the composer with "Opened <app>. Not what you wanted?", Try something else (re-asks with a note naming the previous tool/package; result still validated by Actions) and Clear. Later returns land on a clean home and empty composer.
- Fixed the underlying bug: `screen()` copied the composer text back into the draft after an action, so the old prompt reappeared.
- Smoke test and fake stream cover send button and retry; docs and What's new (0.5.1) updated.
