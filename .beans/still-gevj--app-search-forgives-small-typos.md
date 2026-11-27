---
# still-gevj
title: App search forgives small typos
status: completed
type: feature
created_at: 2026-11-27T18:28:47Z
updated_at: 2026-11-27T18:28:47Z
---

Report ca5f5ca1 (0.10.7): Pedro typed 'apo' looking for Spotify (thumb hit A instead of S). Search should tolerate small mistakes with balanced ranking: exact/prefix matches first; when nothing matches, show the likely intended apps based on a tiny mistake (neighbouring keys, a missing/extra/swapped letter).

- [x] Typo-tolerant matching, keyboard-neighbour aware, with ranking
- [x] Fallback 'did you mean' when nothing matches
- [x] Used in every app search field
- [x] Unit tests incl. apo → Spotify
- [x] What's new

## Summary of Changes

- `AppMatch.find` adds close matches below every exact one: a weighted Damerau–Levenshtein distance (`slips`) from the typed letters to the start of the name or of a word in it. A QWERTY-neighbour substitution or a swap costs 3; any other substitution, or a missing or extra letter, costs 4. The budget is 0 for 1–2 letters, 4 for 3–5 and 8 for 6+. Close matches only top the list up to 3 (`FEW`), and while something matches exactly only a cost-3 slip may join.
- Every app search uses it: the composer pills, Find an app in the shortcut sheet (including add mode), All apps and Settings › Shortcuts (the last two previously used a plain `contains`, so typing now ranks results too). When every result is a close match, a soft sans 15sp "Close matches" line sits above them.
- 7 new JVM tests in `AppMatchTest` with a realistic phone list (15 in the class, all passing), including a timing check of 400+ apps per keystroke.
- What's new entry `0.10.8-close-app-matches` with `close-app-matches.jpg`; docs/implementation.md and DESIGN.md updated.
- Results don't animate (rows are swapped in place), so check-motion didn't apply.
