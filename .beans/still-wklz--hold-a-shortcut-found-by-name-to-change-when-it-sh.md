---
# still-wklz
title: Hold a shortcut found by name to change when it shows
status: in-progress
type: bug
priority: normal
created_at: 2026-12-24T09:30:55Z
updated_at: 2026-12-24T09:31:23Z
---

From a phone report (e07d954b-5d7a-4c9a-8efb-00ed45522c67, build 0.12.0): at 09:23, Slack was hidden by its 9:30 schedule. Pedro found it by name in the shortcut sheet's find, held it (app menu context sheet_find), and the menu had no way to edit its schedule. He expects "When it shows…" there too.

## Checklist
- [ ] "When it shows…" in the hold menu for shortcuts found by name (sheet find), including hidden-by-schedule ones
- [ ] Same everywhere a shortcut's hold menu appears, consistently
- [ ] Checked on the emulator by eye
- [ ] What's new entry crediting the report
- [ ] Validation per AGENTS.md
