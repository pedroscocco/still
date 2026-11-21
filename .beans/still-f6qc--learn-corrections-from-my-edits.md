---
# still-f6qc
title: Learn corrections from my edits
status: completed
type: task
priority: normal
created_at: 2026-11-21T15:18:23Z
updated_at: 2026-11-21T18:23:13Z
parent: still-k0w6
blocked_by:
    - still-swjr
---

Phase 3, task 7. Plan: docs/notes/2026-11-21-voice-research.md

## Checklist

- [x] `Corrections.java`: word-level diff of dictated span vs sent text, spelling-level 1–3 word pairs
- [x] Unit tests (`CorrectionsTest`, 45): negatives, casing, punctuation, possessives, storage, offer
- [x] Pairs in prefs on the phone only, capped at 50 (least recently seen dropped); diagnostics count only
- [x] Composer learns (insert, clean-up swap, T fill) and offers under the status line
- [x] Report note learns (landed words) and offers under its status line
- [x] Add → alias or new Vocabulary term; Not now → never again; 3 unanswered showings → let go
- [x] Calm entrance after page and keyboard settle; check-motion traces; light, dark, animations off on own AVD
- [x] What's new entry (0.10.1) with `learned-corrections.jpg`
- [x] docs/implementation.md, DESIGN.md, research note
- [x] Validations: backend tests, assembleDebug + lintDebug, unit tests

## Summary of Changes

- New `Corrections` (written fresh, VocaPhone's idea): remembers each dictated span as it landed in the composer or report note, diffs it against the sent text on send (LCS over words, punctuation stripped, case-insensitive matching, typed text around spans ignored) and keeps "heard → corrected" pairs that are spelling-level fixes of 1–3 words (spacing, inner-capital case fix, edit distance < 0.4, or a ≥4-letter shared prefix like Porto → Portugal). Rejects deletions, additions, rewordings, punctuation/case-only edits, short one-word aliases (≤3 letters) and pairs made only of everyday words, days and months.
- Pairs stored in the `learnedCorrections` pref (max 50). After two sightings the next composer/report note shows "Always write **X** for “y”?" with Add / Not now. Add appends the alias (or creates the term) in `dictationWords`; Not now and three unanswered showings mark it answered.
- Offer motion: waits for the page and keyboard to settle (≥300 ms, 200 ms still, ≤1.6 s), then fades in rising 6dp, 280 ms decelerate; exit fades out 160 ms accelerating. Traced with check-motion (`offer_top`, `offer_alpha`).
- Small shared-code additions: `MainActivity` (dictated spans, offer row, learn on submit) and `ReportDialog` (dictated spans, offer row, learn on submit).
- Dictate anywhere doesn't learn. Home listen sent directly from home doesn't learn (there's no editing step).
