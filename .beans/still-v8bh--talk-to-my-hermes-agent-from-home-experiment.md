---
# still-v8bh
title: Talk to my Hermes agent from home (experiment)
status: completed
type: feature
priority: normal
created_at: 2026-11-23T09:07:03Z
updated_at: 2026-11-23T09:36:03Z
blocked_by:
    - still-ko1j
---

From report 7e848d51. When the experiment is on, talking from home goes to Pedro's Hermes agent on his Mac (via the Mac companion, Hermes's local API server) instead of the ChatGPT assistant; replies are text. Later: the dictation pebble in other apps could also reach Hermes, but plain dictation must stay easy — needs careful UX design first.

- [x] Companion proxies to Hermes API server (localhost)
- [x] Home talk routes to Hermes when on
- [x] UX proposal for Hermes from the pebble without hurting dictation

## Summary of Changes

- Companion: `backend/experiments/hermes.mjs`. `POST /v1/experiments/hermes/chat` proxies to Hermes's API server (`/v1/chat/completions`, stream) on loopback only, one Hermes session per home chat (`X-Hermes-Session-Id: still-home-<chat>`), streaming NDJSON (text, tool name only, keepalive `wait`, done/error). `GET …/health` checks the key. The key comes only from `.local/hermes.json` (mode 600, read per request), never logged or sent. An approval request stops the turn with a clear message. `scripts/setup-hermes.mjs` writes the config (and, when the coordinator asks, Hermes's .env) without printing the key; `scripts/fake-hermes.mjs` stands in for Hermes.
- Phone: `HermesExperiment`. With it on, home talk and the composer go to Hermes (no ChatGPT sign-in needed); "Asking Hermes…", "Hermes is using terminal…", a quiet "Hermes" label on the answer page, Reply (same conversation) and Done (ends it). Conversations last 10 min after the last turn. Clear errors, no fallback to ChatGPT. Replies never reach Actions. Off is exactly today's behaviour (checked on the emulator).
- Tests: `backend/test/hermes.test.mjs` (8 tests with a fake Hermes). Emulator: pairing, Test Hermes, composer ask, Reply continues, Done starts fresh, tool status during a 12 s wait, Hermes error, Hermes down, experiment off → ChatGPT sign-in message. Home *voice* path not run on the emulator (needs the 670 MB speech model and a microphone); it goes through the same `ask()`.
- Design: docs/notes/2026-11-23-hermes-from-the-pebble.md (three options, recommends hold-the-pebble); follow-up bean still-470z (draft).
- What's new 0.10.5 entry with screenshot. Hermes itself is not enabled; steps are in docs/implementation.md#hermes-from-home.
