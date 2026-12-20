---
# still-0gdm
title: 'Banking apps trust Still: Play Store release and clean permissions'
status: in-progress
type: epic
priority: normal
created_at: 2026-11-30T11:36:56Z
updated_at: 2026-12-20T19:16:04Z
---

2026-11-30: Nubank refused to open while Still was installed (suspicious app), so Pedro uninstalled Still. Play Protect already flagged it 'Harmful app'. Goal: find the cause, clean up what's sketchy, publish through Google Play (developer account, signing) so his bank and Play Protect accept it. Don't install on Pedro's phone until this is solved (.local/no-phone-install).



**Finding 2026-12-20:** sideloaded 0.11.0 + Still's accessibility OFF → Nubank opens. Accessibility ON → black screen. Play-installed apps with accessibility (AppBlock, Wispr Flow) are tolerated. Play install may still let us keep accessibility on; untested.
