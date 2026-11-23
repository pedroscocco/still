---
# still-ko1j
title: 'Experiments: try new features behind switches I can turn off'
status: completed
type: feature
priority: normal
created_at: 2026-11-23T09:07:03Z
updated_at: 2026-11-23T09:36:03Z
---

From report 7e848d51. Pedro wants to try crazy ideas and turn them off cleanly, back to how things were. A Settings › Experiments page; each experiment lives in its own module behind one switch, off means the app behaves exactly as before. Conventions written in AGENTS.md so every future experiment follows them.

- [x] Experiments registry + Settings page
- [x] Module conventions in AGENTS.md / docs
- [x] First experiment uses it (Hermes)

## Summary of Changes

- Phone: `Experiment` (interface: id, title, one-line description, optional settings rows, `off`, plus nested hook interfaces) and `Experiments` (the registry `ALL`, one line per experiment; `hook(context, Kind.class)`; the Settings › Experiments page with one switch per experiment, all off by default). Settings has an Experiments section linking to it; Back returns to Settings.
- Companion: `backend/experiments/index.mjs` registry; `server.mjs` hands `/v1/experiments/<id>/…` to the module after the pairing check.
- Hook points are marked `// Experiments hook` (MainActivity.ask, sendFromHome, the composer hint, answerScreen; server.mjs). Shared-code changes kept small: `Assistant.Running` (a cancel interface, so `running` can be another assistant's request) and `Assistant.Listener.working` (a default no-op).
- Conventions in AGENTS.md (short) and docs/implementation.md#experiments: how to add one, hook points, removable by deleting its files and registry lines, names (`experiment_<id>` pref, `exp_<id>_…` diagnostics, `/v1/experiments/<id>/` routes, `.local/<id>.json` config).
- First experiment: Hermes from home (still-v8bh). What's new 0.10.5 entry with screenshot.
