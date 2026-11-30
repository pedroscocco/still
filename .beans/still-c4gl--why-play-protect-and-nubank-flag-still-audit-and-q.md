---
# still-c4gl
title: 'Why Play Protect and Nubank flag Still: audit and quick fixes'
status: completed
type: task
priority: normal
created_at: 2026-11-30T11:36:56Z
updated_at: 2026-11-30T11:42:26Z
parent: still-0gdm
---

Research what Play Protect and Brazilian banking apps (Nubank) detect: accessibility service, overlays, self-installing updates, usage access, notification listener, sideloaded/unverified source. Audit Still's manifest and code; remove or isolate anything unused or risky; report the likely trigger and what Pedro can test.

## Checklist

- [x] Read AGENTS.md, README, implementation
- [x] Audit manifest, merged release manifest, code (overlays, queries, reflection, dynamic code, native libs, cleartext, debug hooks)
- [x] Research Nubank / Brazilian banks, anti-fraud SDKs, Pix trojans
- [x] Research Play Protect verdicts, appeal, developer verification, Play Integrity
- [x] Rank likely triggers
- [x] Findings doc: docs/notes/2026-11-30-why-banks-flag-still.md
- [x] Validate (backend tests, assembleDebug + lintDebug)

## Notes

- Nubank is a named early-access partner of Play Integrity's App Access Risk verdict, which reports any enabled accessibility service from a non-Play app as UNKNOWN_CONTROLLING. Grace Launcher (sideloaded, accessibility) got the identical Nubank message in Oct 2026.
- Play Protect dev guidance: sideloaded apps declaring accessibility or a notification listener are high-risk. Still declares both (CatchupListener even while disabled).
- Audit: every permission is used, the merged release manifest adds nothing, debug hooks are debug-only, release has no cleartext, no reflection/dynamic code/SMS/device admin/MediaProjection/SYSTEM_ALERT_WINDOW.

## Summary of Changes

- Added docs/notes/2026-11-30-why-banks-flag-still.md (findings, ranked triggers, proposals, a safe test for Pedro, sources).
- Added a "Banking apps" paragraph to docs/implementation.md#dictate-anywhere.
- No app code or manifest changes: the audit found nothing unused, nothing leftover, and no debug hooks in release. Further reductions remove features, so they are proposed in follow-up beans instead.
- Validation: backend tests 47/47 pass; assembleDebug + lintDebug pass. Nothing installed anywhere; no emulator needed (no visible change).
