---
# still-f9wb
title: Block websites, not just apps
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T13:19:25Z
parent: still-v7dn
blocked_by:
    - still-ti34
    - still-73pk
---

- [x] Read the browser address via the accessibility service, only for chosen sites
- [x] Model: Block.sites (normalised domains, subdomains match), loosens + lock snapshot, tests
- [x] Detection: URL bar by view id in Chrome, Brave, Edge, Firefox, Samsung Internet; content events only while sites are listed
- [x] Cover: BlockActivity titled with the domain; Back goes home; steps aside when unlocked
- [x] Settings: Websites section with "Add a website"
- [x] Emulator check in Chrome (youtube.com covered, other sites not)
- [x] What's new entry and screenshot; docs

## Summary of Changes

- `Sites` (new): `normalise` (strips scheme, user, port, path, query, `www.`; refuses searches, bare words, IPs), `match` (domain or subdomain, most specific wins), `site:<domain>` keys, and `URL_BARS` view ids per supported browser.
- `Block`: `sites` list, `holds(key)`, `keys()`; new `create`/`edited` overloads taking sites (old signatures kept, `edited` keeps sites); needs an app or a website; `loosens` refuses removing a site; JSON `sites` (omitted when empty), so the lock snapshot carries it.
- `Blocks`: matches by `Block.holds`, so site keys work through status/isLockedNow/useUnlock/unlockEndsAt; `blockedSites()`; a site belongs to one block. Small additive changes only (shared with the NFC unlock task).
- `BlockWatch`: while any block lists sites, adds `typeWindowContentChanged` at run time; browser events schedule one address-bar read (300 ms) of the front supported browser, skipped while the bar is focused; matches are acted on like apps (cover, timed unlock, hours, day change). Only the matched key is logged. `DictateService` ignores content-change events. Service config adds `flagReportViewIds`; description and summary updated.
- `BlockScreen.label` shows the domain for a site key. `BlocksPage`: Websites section (list with Remove/Held, "Add a website" field, browsers + accessibility note), list rows and lock text include sites.
- Tests: `SitesTest` (10 tests). Emulator (Chrome, API 36): youtube.com and m.youtube.com covered, typing in the bar not covered, example.com and notyoutube.com not covered, Back goes home, ticking the habit lets Chrome through, a typed full Reddit URL is saved as reddit.com.
- Not tested on a device: Brave (id from brave-core source: `BraveActivity` uses Chromium's `R.id.url_bar`; fairly confident), Edge, Samsung Internet, Firefox (least confident: newer Firefox toolbars may not expose those ids).
