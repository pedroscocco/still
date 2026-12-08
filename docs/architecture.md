# Architecture proposal

Status: long-term design. Version 0.11 implements the launcher, habits and blocks, and a single-turn, on-phone assistant (ChatGPT sign-in, on-device dictation) whose only actions are a small validated set of intents, the start of the action executor below; see [current implementation](implementation.md). Kotlin/Compose remains an option for a later UI rewrite. Personal-service integrations, content selection from a library, and policy control are still proposals.

## Launcher

Register a Home activity and let the user select it as the default launcher. Provide a small essential-app list, app discovery, and intention actions. It owns its home screen and app list, not the entire Android UI.

Retain the system lock screen, authentication, notification shade, and recent-apps implementation initially. Test navigation behavior on the actual device.

## Action executor

Expose a narrow, typed action registry, initially:

- `navigate(destination, travelMode)`
- `openReadingItem(itemId)`
- `launchApp(packageName)`
- Later: `captureNote(text, destination)`

Execution flow:

1. Accept an explicit user request through a button, text, or press-to-speak.
2. Resolve it to a typed action, using a model only where useful.
3. Validate arguments and check local policy independently of the model.
4. Request clarification or confirmation when ambiguity or consequence warrants it.
5. Execute via an Android intent/deep link or an authenticated service adapter.
6. Report success, failure, or handoff accurately. Opening an external app does not prove the downstream task completed.

Use supported APIs and deep links first. Accessibility-based automation is a separately permissioned, deferred fallback, with per-app reliability and distribution constraints.

## Personal services and recommendation selection

Define adapters around the owner's actual stack once identified. Keep model providers replaceable. Do not assume the model runs locally or that all inference requires a remote backend.

The content selector consumes an approved library and explicit preferences. It filters by available time, format, goals, and prior consumption, then selects a bounded result. Treat retrieved text, webpages, and app content as untrusted data, never as authority to change policies or invoke additional tools.

Store only the context needed for each integration. Keep credentials out of model prompts and use Android-protected storage where appropriate. Establish retention and synchronization behavior before importing personal content.

## Policy controller

Phase one: launcher-level visibility and launch checks. These are convenience controls and can be bypassed through other entry points.

Later: an optional Device Policy Controller provisioned as device owner. Explore package suspension/hiding, installation restrictions, and persistent launcher selection. Lock task mode is optional and must be evaluated for everyday phone usability.

Device owner is not root, does not grant access to arbitrary private app data, and has API/package exceptions. Normal enrollment generally requires initial setup or a factory reset. Develop and test on a spare device with a documented recovery procedure.

## Assistant entry point

Start with visible text and press-to-speak controls. Evaluate the default assistant role and VoiceInteractionService later. Do not promise hardware-button invocation or low-power hotword support before testing device-specific behavior.

## Reliability and authority

- The launcher and essential app access must work offline and without the model.
- Model output cannot directly execute shell commands or change device policy.
- Consequential external actions, such as sending messages or spending money, require an explicit execution policy before support is added.
- Record minimal local action outcomes without logging secrets or full private content by default.
- Keep user-controlled recovery available if the launcher or controller fails.

## OS strategy

Support a maintained Android installation first. An official GrapheneOS installation may be a future base on supported hardware, subject to required-app compatibility and provisioning tests.

Only consider OS modifications for demonstrated needs such as replacing secure SystemUI surfaces or introducing a narrowly scoped privileged service. A fork adds signing, verified boot, device integration, security updates, and OTA maintenance responsibilities.
