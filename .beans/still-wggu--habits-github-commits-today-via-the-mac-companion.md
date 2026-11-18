---
# still-wggu
title: 'Habits: GitHub commits today, via the Mac companion'
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T13:20:00Z
parent: still-v7dn
blocked_by:
    - still-ti34
---

- [x] Companion checks commits; phone reads it over the existing Tailscale link

## Summary of Changes

Built together with the script-number habit (still-wggu / still-yrjh share `CompanionSource` and `backend/habits.mjs`).

- Companion: `backend/habits.mjs` and two routes in `backend/server.mjs`. `GET /v1/habits?days&tz&keys&github=1` returns script values and GitHub commits per local day in the phone's zone. `POST /v1/habits/value` sets a key's value for a day.
- GitHub: sign-in from `.local/github-token` or `gh auth token`, never logged. Reads the user's events and runs `compare before...head` per push, because GitHub's PushEvent payloads no longer list commits (checked against the real API). Counts every commit a push adds, once, on the day it was first pushed. Pedro's commits are authored as a second linked account (`my-second-account`), so filtering by author would count nothing. Results are cached for 60 s.
- Script auth: per-key secret HMAC-SHA256(pairing token, "still-habit:"+key). Both sides derive it, so nothing is stored or registered. It can set only that key; every other route still needs the pairing token.
- Phone: kinds `GITHUB_COMMITS` and `WEBHOOK` (its key lives in `Habit.app`), `CompanionSource` (own file), registered in `HabitSources`. The edit page shows the key and a tap-to-copy curl line (sensitive clipboard) via `CompanionSource.ScriptPanel`.
- Small additive edits in shared habit code: `Habit` (two kinds, `KEY`, WEBHOOK keeps its key, `targetText` trims), `HabitsPage` (panel shown for WEBHOOK; `app` only carries APP_MINUTES's package), `Habits.availabilityChanged()` (rows re-render when the companion reports or clears a problem).
- Tests: `backend/test/habits.test.mjs` (auth, validation, persistence, GitHub mocked: zones, dedupe, new branches, old payloads, errors) and `CompanionSourceTest` (query, parsing, a shared HMAC vector with the backend, curl line, keys).
- E2E on emulator `Still_wggu_Pixel_9a_API_36` (since deleted) against a throwaway local companion with the real `gh` sign-in: the curl line copied from the phone set a value, the same secret was refused for another key, the list showed "12 of 10 · done" and "0 of 3 commits", the note "Run “gh auth login” on the Mac." appeared live with gh unavailable, and tapping the row recovered it.
- Docs: implementation.md (Companion habits, HTTP contract, HabitSource list), setup.md (gh auth), README; What's new 0.9.0-companion-habits with a screenshot.
