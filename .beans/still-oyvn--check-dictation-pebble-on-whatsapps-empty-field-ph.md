---
# still-oyvn
title: Check dictation pebble on WhatsApp's empty field (phone/emulator)
status: todo
type: task
created_at: 2026-11-22T12:46:58Z
updated_at: 2026-11-22T12:46:58Z
---

Follow-up to still-ata4. The placeholder fix (DictateService.typed) is covered by JVM unit tests only; no emulator field exposing its hint as text was built and WhatsApp wasn't tried.

- [ ] On Pedro's phone after 0.10.3: dictate into an empty WhatsApp message; the text starts with the words, no 'Message'
- [ ] Check dictate_anywhere_insert diagnostics show set_text and the clean-up swap still lands (dictate_anywhere_tidy swapped/same)
