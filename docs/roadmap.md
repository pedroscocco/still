# Roadmap

These are scope gates, not calendar estimates.

## Delivered in 0.1

The user narrowed the first release to a minimal launcher and Mac/Codex chat: app list/search, favorites, assistant button, persistent chat, Tailscale connection, companion LaunchAgent installer, and signed APK update flow. See [implementation](implementation.md). Navigation, reading selection, voice, and device-owner management below remain future milestones; the original milestone 1 is not fully complete.

## 0 — Establish the target

- Identify the phone model, Android version, and whether a spare device is available.
- List essential apps and services, including calls, messaging, maps, banking, and authentication.
- Identify the personal content library, note destination, backend, and model preferences.
- Confirm the working assumption of personal sideloading before choosing distribution constraints.

Done when the first implementation has a concrete device and two useful integrations to target.

## 1 — A useful launcher

- Initialize the native Android project and documented build/install workflow.
- Implement default Home selection, five configurable essential apps, and app discovery.
- Add text commands with deterministic parsing first; support Maps directions handoff.
- Add a bounded “something to read” action using a small curated local fixture library.
- Add press-to-speak once the basic action flow works.
- Provide a visible route back to system settings and the previous launcher.

Acceptance: install on the target device; Home reliably opens Still; essentials work offline; a destination opens Maps with the intended parameters; a time-budget request produces one suitable item; invalid input and unavailable apps fail clearly. No model is required to open an app.

## 2 — Personal integration

- Replace the fixture library with an adapter to the owner's chosen source.
- Add explicit preferences, goals, and consumption history.
- Introduce model-assisted action interpretation behind the typed executor.
- Add note capture and decide which processing stays on-device.

Acceptance: demonstrate navigation, content selection, and note capture end to end. Test service failures, expired credentials, ambiguous requests, and untrusted content attempting to trigger unrelated actions.

## 3 — Enforced availability

- Prototype a device-owner controller on a spare device.
- Document enrollment, backup implications, removal, and recovery.
- Implement an explicit package allowlist and evaluate suspension/hiding semantics.
- Test bypass routes, reboot behavior, and access to essential phone functions.
- Evaluate lock task mode only if ordinary policy controls are insufficient.

Acceptance: restrictions work beyond the launcher; essential workflows survive reboot and offline use; recovery is demonstrated. Do not claim tamper-proof enforcement.

## 4 — Daily-use refinement

Evaluate default-assistant integration, notification handling, a bounded reading interface, battery behavior, and deliberate focus sessions based on observed friction.

## 5 — Decide whether an OS fork is necessary

Write a concrete requirement that supported APIs cannot meet. Compare accepting the limitation with maintaining a narrowly scoped OS change. Do not begin a distro solely for visual branding or launcher customization.
