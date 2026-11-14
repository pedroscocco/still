---
# still-klfv
title: 'Coordinator setup: beans, thread memory, compaction re-brief'
status: completed
type: task
created_at: 2026-11-14T11:55:52Z
updated_at: 2026-11-14T11:55:52Z
---

Set up this thread as the always-on coordinator.

## Summary of Changes
- Beans (hmans/beans 0.4.2) initialised in the repo, prefix `still-`. Ideas use status `draft` + tag `idea`; items waiting on Pedro carry tag `needs-pedro`.
- Thread-only memory in Claude Code's auto-memory dir for this workspace (coordinator playbook, user profile, deployment facts).
- SessionStart hook in `.claude/settings.local.json` (gated on this T3 thread id) re-injects the playbook and open beans after startup, resume, clear and compaction.
