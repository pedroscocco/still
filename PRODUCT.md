# Product

<!-- impeccable:product-schema 1 -->

Written 2026-11-15 by the design sub-agent from the repository docs and Pedro's redesign brief. No interview round ran (a subagent working from a brief); facts marked *inferred* come from the brief rather than a confirmed answer.

## Platform

android

Android 13+ only, one phone (Pedro's Pixel), sideloaded and signed personally. Java and native Android views; no Compose, no AndroidX.

## Users

One person: Pedro, the owner and developer, using Still as the home screen of his everyday phone. He wants the phone to feel like a deliberately configured tool, close to a dumb phone in daily use, with intelligence available when it removes work. He often dictates rather than types.

## Product Purpose

Still is a quiet Android launcher. Home shows the time, date, weather and a greeting, with one control: the assistant button. The assistant is single-turn: a prompt either opens an app with everything pre-filled (directions, a search, a drafted message, a timer, an alarm, an event) through validated tools, or shows one short answer. Success is completed intentions and less unwanted screen time, not engagement.

## Positioning

A launcher that is mostly empty on purpose, with a one-shot assistant that runs from the phone on the owner's ChatGPT plan and can only act through a small set of validated, inspectable actions. Nothing is sent, booked or bought on its own.

## Operating Context

- Seen dozens of times a day, for a second or two, between other things; often in daylight, often at night in bed.
- The assistant is used on the move: tap, say or type one thing, leave.
- Settings is hidden behind a long-press and visited rarely.
- Shake-to-report sends reports (a note, and the screenshot only if marked) to the Mac companion; What's new explains each update on the phone and quotes the report it fixed.

## Capabilities and Constraints

- Screens: Home (with a habit line once habits exist, and with the Catch-up experiment on, one line saying whether a notification needs you), Catch-up (what's waiting, sorted into Needs you, For later and Noise; it only reads, never silences or removes), Habits (today's list with drag to reorder, the last five weeks, screen time this week, add/edit), a habit widget for other launchers and the lock screen, Blocked apps (list, add/edit), Block screen, Focus timer, Assistant composer (with app suggestions, talk/send button, "Not what you wanted?" retry row), Answer, Settings, All apps, Report dialog (note, dictation, screenshot thumbnail with markup, sent only if marked), What's new card, system dialogs and toasts.
- On-device dictation (~670 MB model, downloaded once). App names launch offline without the model.
- Fonts and images must ship in the APK; no network fonts. English-only UI.
- Assistant replies are text, never device commands. Do not depict capabilities that do not exist: Blocks gate apps opened from Still, and also apps opened from notifications, recents or other launchers only while Still's accessibility switch is on; blocked websites are caught only with that switch on, and only in Chrome, Brave, Firefox, Edge and Samsung Internet (the block screen covers them; nothing is closed or force-stopped). There is no device-owner enforcement yet.

## Brand Commitments

- Name: Still (a codename). The mark is two upright bars (a pause).
- Copy is short, plain and calm: "Ask, or open something", "Not what you wanted?", "Got it". Keep existing copy unless a review finds a real problem.
- *Inferred from the brief:* Pedro asked for "good looking, pleasant", one ink on paper, calm, hand-made, warm, playful but quiet; light and dark following the system theme. Inspiration is private and must not be copied or committed.

## Evidence on Hand

- Real data on screen is the owner's own: time, weather, his name, his prompts and reports. Screenshots that show private content (report screenshots) never go into Git.
- What's new images are cropped emulator screenshots (`scripts/whatsnew-shot.py`).

## Product Principles

1. The home screen stays sparse; nothing on it asks for attention it hasn't earned.
2. One thing at a time: one prompt, one result, then back to a quiet screen.
3. Ordinary actions work without a model or network.
4. Delight lives in small details, never in feeds, badges or streaks.
5. Every action is inspectable and validated; the interface never implies more than the phone does.
6. **Pleasant is a core value, not polish.** Still asks people to do hard things: keep habits, quit compulsive apps and sites, use the phone as it's meant to be used. Still doesn't do the work for them; it makes doing the right hard thing feel good. Home is the screen seen most, so visual consistency, smooth motion, careful design and pleasant illustration are part of the reward for following through. Jank, jumps and generic-looking UI are bugs.
7. **Everything shipped is checked by eye.** Every visible change is looked at on the emulator before it ships, and every animation is recorded and checked frame by frame for smoothness (the `check-motion` skill), not just reasoned about. Taste is Still's own (DESIGN.md), not generic good looks.

## Accessibility & Inclusion

Single owner, no stated needs beyond platform defaults. Keep 48 dp touch targets, sp text that follows the system font scale, content descriptions on icon buttons, and contrast of at least 4.5:1 for text in both themes.
