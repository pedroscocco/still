# Product vision

The owner's raw thinking lives in [notes/](notes/), starting with [a smart layer between me and my phone](notes/2026-11-14-smart-layer.md).

## Purpose

Make a capable smartphone feel like a deliberately configured tool: almost a dumb phone in daily use, with intelligence available when it removes work.

The owner chooses which apps are available, when they are available, what content deserves attention, and which services receive their data. The experience should integrate with the owner's existing stack rather than require a new ecosystem.

## Core experiences

### Go somewhere

“Walking directions to the station.” Resolve the destination, ask only if ambiguous, and open the navigation app with the route configured. Avoid a conversational detour.

### Use spare time deliberately

“I have ten minutes; give me something to read.” Select one item from approved sources or a saved library using explicit interests, goals, time budget, and consumption history. Explain the choice briefly and open the item directly. End at completion; do not create an endless feed.

### Capture and return

“Save this thought.” Send a note to the chosen destination, acknowledge completion, and return to a quiet screen.

### Choose availability

Keep essentials accessible. Hide distractions in the initial launcher; later enforce package-level restrictions with device-owner management. Make the difference between hiding and blocking explicit.

## Principles

- Optimize for completed intentions and less unwanted screen time.
- Keep ordinary actions available without a model or network connection.
- Use voice and text as shortcuts, not mandatory interfaces.
- Prefer direct integrations over simulated taps.
- Keep preferences and rules inspectable and editable.
- Let the owner explicitly change policy; the assistant cannot rewrite it implicitly.
- Make recommendation sources finite and chosen by the owner.
- Preserve a recovery path and access to essential phone functions.

## Initial boundaries

No custom ROM, replacement secure lock screen, autonomous control of every app, always-listening hotword system, or public app-store release in the first milestone. These are deferred decisions, not permanent exclusions.

Opening a selected item in a third-party app does not remove that app's feed or recommendations. A controlled reading surface may be needed later to deliver a bounded session end to end.

## Success signals

Evaluate the prototype through actual daily use: task completion, failed actions, unnecessary interactions, unwanted scrolling after handoff, and whether essential functions remain dependable. Collect any telemetry locally and intentionally; do not optimize for engagement.
