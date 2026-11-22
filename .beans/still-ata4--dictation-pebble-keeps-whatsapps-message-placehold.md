---
# still-ata4
title: Dictation pebble keeps WhatsApp's 'Message' placeholder and adds words after it
status: completed
type: bug
created_at: 2026-11-22T12:44:42Z
updated_at: 2026-11-22T12:44:42Z
---

Pedro dictated with the pebble into an empty WhatsApp message field; the result was 'Message All good. I'm having some people as well, by the way.' The placeholder 'Message' was treated as real text. DictateService.insert/swap only check isShowingHintText(), which WhatsApp apparently doesn't report.

- [x] Treat the field as empty when its text is just the placeholder (isShowingHintText, text equals getHintText(), or other reliable signals)
- [x] Test a field that exposes its hint as text without the flag (JVM unit tests on `DictateService.typed`; no emulator field, see follow-up bean)
- [x] What's new entry

## Summary of Changes

- `DictateService.contents(node)` / `typed(text, showingHint, hint, description, tooltip, selStart, selEnd)`: one helper for what's really in the field, used by both `insert` and `swap`. Empty when `isShowingHintText()`, when the trimmed text equals the trimmed hint (unless the cursor is reported past 0, so really typed "Message" is kept), or when no-hint fields report their content description or tooltip as text with the cursor at 0. No language-specific hint words.
- Since the placeholder is now "", `Placed` offsets are computed against the real (empty) text, so the clean-up swap finds the words.
- Unit tests `placeholderIsNotText`, `realTextIsKept` in `DictateServiceTest`.
- What's new 0.10.3 entry (icon `mic`); docs/implementation.md "Inserting" updated.
- Not tested on an emulator or WhatsApp; follow-up bean created.
