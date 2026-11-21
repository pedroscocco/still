---
# still-17h5
title: Keyboard follows the finger when pulling the shortcut sheet down
status: todo
type: task
created_at: 2026-11-21T12:03:19Z
updated_at: 2026-11-21T12:03:19Z
---

Found while checking still-17i2 with the check-motion skill. Pulling the open sheet down by hand slides it behind the keyboard, which stays up until release and then hides on its own curve. Consider a controlled IME animation (WindowInsetsController.controlWindowInsetsAnimation) so the keyboard tracks the finger and both leave as one. Verify with Gboard and SwiftKey on a phone; record before/after with scripts/motion-check.py.
