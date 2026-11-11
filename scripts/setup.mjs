#!/usr/bin/env node
import { mkdir, writeFile, access } from 'node:fs/promises';
import { randomBytes } from 'node:crypto';
await mkdir('.local', { recursive: true, mode: 0o700 });
try { await access('.local/token'); } catch { await writeFile('.local/token', randomBytes(32).toString('hex')+'\n', { mode: 0o600, flag:'wx' }); }
console.log('Pairing token ready in .local/token. It is never embedded in the APK.');
