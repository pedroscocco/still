---
# still-jkkv
title: Remove unused Codex job runner from the Mac companion
status: todo
type: task
priority: low
created_at: 2026-11-14T11:55:52Z
updated_at: 2026-11-14T11:55:52Z
---

`/v1/jobs` and `backend/runner.mjs` are unused since app 0.4.0 (assistant runs on the phone). Remove them, their tests and docs references once no phone runs <0.4.0.
