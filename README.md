# Still

**A quiet Android phone, integrated with your life.**

Still is a temporary codename for a personal Android environment that helps you finish a task and put your phone away. It combines a minimal launcher, explicit app policies, and an assistant connected to your own services and preferences.

The assistant performs useful actions instead of becoming another destination: open directions, capture a thought, or choose one worthwhile thing to read in the time available.

## Status

Planning only. This repository contains initial product and technical documentation; there is no Android application yet. The working assumption is a personal, sideloaded setup. Device choice, backend integrations, and eventual public distribution are undecided.

## Starting point

Build above a maintained Android OS:

1. A native launcher with a small set of essential apps and intentional actions.
2. An action executor connected to Android intents and personal services.
3. Optional device-owner management for enforced app restrictions.

Keep Android's secure lock screen initially. Consider an OS fork only after a concrete requirement exceeds supported application and device-management APIs.

## Documents

- [Product vision](docs/vision.md): goals, interaction principles, and boundaries.
- [Architecture](docs/architecture.md): components, permissions, and execution model.
- [Roadmap](docs/roadmap.md): milestones and acceptance criteria.
- [Research and decisions](docs/research.md): platform constraints, sources, and open questions.

## Development

The first implementation milestone is a Kotlin/Jetpack Compose launcher prototype. SDK levels, package identifier, build tooling, and backend protocol will be selected when implementation starts and the target device is known.

Do not commit credentials, private content, signing keys, or device identifiers. No open-source license has been selected.
