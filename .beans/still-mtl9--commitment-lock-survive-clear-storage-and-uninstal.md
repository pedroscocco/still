---
# still-mtl9
title: 'Commitment lock: survive Clear storage and uninstall'
status: todo
type: task
created_at: 2026-11-18T12:14:12Z
updated_at: 2026-11-18T12:14:12Z
parent: still-v7dn
---

A commitment lock lives in Still's private prefs, so Settings › Apps › Still › Clear storage or uninstalling removes it. A manageSpaceActivity was tried in still-qzid: on Android 16 Settings greys Clear storage out permanently (locked or not), and uninstall still works, so it wasn't kept. Real protection needs device-owner (or device-admin uninstall block); decide with Pedro whether it's wanted.
