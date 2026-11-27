---
# still-gevj
title: App search forgives small typos
status: in-progress
type: feature
created_at: 2026-11-27T18:28:47Z
updated_at: 2026-11-27T18:28:47Z
---

Report ca5f5ca1 (0.10.7): Pedro typed 'apo' looking for Spotify (thumb hit A instead of S). Search should tolerate small mistakes with balanced ranking: exact/prefix matches first; when nothing matches, show the likely intended apps based on a tiny mistake (neighbouring keys, a missing/extra/swapped letter).

- [ ] Typo-tolerant matching, keyboard-neighbour aware, with ranking
- [ ] Fallback 'did you mean' when nothing matches
- [ ] Used in every app search field
- [ ] Unit tests incl. apo → Spotify
- [ ] What's new
