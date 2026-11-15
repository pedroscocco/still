// What's new entries ship in the APK; this keeps them well-formed so a bad entry can't break the card.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
const dir = fileURLToPath(new URL('../../android/app/src/main/assets/whatsnew/', import.meta.url));
const { entries } = JSON.parse(readFileSync(dir + 'entries.json', 'utf8'));
const icons = ['still', 'wave', 'mic', 'report', 'update'];
test('What\'s new entries are well-formed and newest first', () => {
  assert.ok(entries.length > 0);
  const ids = new Set();
  entries.forEach((e, i) => {
    assert.match(e.id, /^[a-z0-9.-]{3,60}$/, e.id); assert.ok(!ids.has(e.id), 'duplicate id ' + e.id); ids.add(e.id);
    assert.match(e.version, /^\d+\.\d+\.\d+$/, e.id); assert.match(e.date, /^\d{4}-\d{2}-\d{2}$/, e.id);
    if (i) assert.ok(entries[i - 1].date >= e.date, 'keep entries newest first: ' + e.id);
    assert.ok(typeof e.title === 'string' && e.title.length >= 3 && e.title.length <= 60, 'title ' + e.id);
    assert.ok(Array.isArray(e.points) && e.points.length >= 1 && e.points.length <= 4 && e.points.every(p => typeof p === 'string' && p.length <= 160), 'points ' + e.id);
    assert.ok(!(e.image && e.icon), 'image or icon, not both: ' + e.id);
    if (e.image) { assert.match(e.image, /^[a-z0-9-]+\.(jpg|png)$/); assert.ok(statSync(dir + e.image).size < 250000, 'image too large: ' + e.image); }
    if (e.icon) assert.ok(icons.includes(e.icon), 'unknown icon ' + e.icon);
    for (const r of e.reports || []) assert.match(r, /^[a-zA-Z0-9_-]{1,80}$/);
    assert.deepEqual(Object.keys(e).filter(k => !['id', 'version', 'date', 'title', 'points', 'image', 'icon', 'reports'].includes(k)), []);
  });
  const used = new Set(entries.map(e => e.image).filter(Boolean));
  for (const file of readdirSync(dir)) if (file !== 'entries.json') assert.ok(used.has(file), 'unused image ' + file);
});
