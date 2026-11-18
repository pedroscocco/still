---
# still-k1c2
title: Unlock by tapping an NFC tag
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T13:31:58Z
parent: still-v7dn
blocked_by:
    - still-ti34
    - still-73pk
---

- [x] Register a tag; tapping it unlocks a block

## Summary of Changes

- **Model.** `Block.tag` holds an optional NFC tag as `Tags.hash(uid)` (salted-prefix SHA-256; the UID itself is never stored). The tag counts as **one more habit in the block's rule**, done once tapped that day. "All of them" needs the tag too, "Any one" lets it open the block alone, "N of M" counts it, and in a TIMED block it banks one unlock a day. This reuses the existing rule instead of adding a "required vs alternative" switch: it's the simplest model that fits Habits First, and both use cases fall out of it. A block may have only a tag.
- **Grants.** `Blocks.tagTapped(hash)` records the tag in the day state (`tags`, keyed by day, block and tag), once a day for every block that has it. `Status.tagged`.
- **Reading.** `Tags` uses reader mode only (`enableReaderMode`) while a block screen with a tag is up (over MainActivity or BlockActivity) or while the registration dialog is open. There are no manifest tag filters and no NDEF writing. Random-UID cards (bank cards, phones) are refused at registration. `NFC` permission plus `android.hardware.nfc` marked not required.
- **UI.** The block screen shows a "Tap your tag" row with the ink mark ("Hold the phone to it", "NFC is off · Tap to turn it on" → NFC settings, "This phone has no NFC"; a wrong tag gets "That’s a different tag."). The edit page has a "Tag to unlock" panel (Add a tag, Change tag, Remove, Turn on NFC), and the lock confirmation lists the tag.
- **Locks.** `Block.loosens` treats the tag as a habit. Removing or swapping it is refused. Adding it is allowed only if the number needed rises ("All of them"), and never for TIMED blocks.
- **Debug.** `TagTestReceiver` simulates NFC state and tag taps on an emulator.
- **Tests.** `BlockTagTest` (13 tests: hash, random UID, rule counting, JSON, day grant and reset, timed banking once, shared tag, swapping, loosening, locks).
- **Docs.** implementation.md (Tag to unlock) and DESIGN.md. What's new: `0.9.0-nfc-unlock` with `nfc-unlock.jpg`.
- **Shared code.** Additive changes to `Block` (new field, overloads of `create`/`edited`), `Blocks` (new `Status` component at the end, `tagTapped`/`knowsTag`, day-state `tags`), `BlockScreen` and `BlocksPage`.
- **Not tested.** Real NFC hardware (the emulator has none). Pedro should try a real tag on the phone.
