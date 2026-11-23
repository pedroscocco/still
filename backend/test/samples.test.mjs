import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, rm, readFile, readdir, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../server.mjs';
import { wavDuration, MAX_SECONDS, RATE } from '../samples.mjs';
const token = 'test-only-token-01234567890123456789';

/** A 16-bit PCM WAV of `seconds` (a quiet tone), with an optional broken format. */
function wav(seconds, { rate = RATE, channels = 1, bits = 16 } = {}) {
  const n = Math.round(seconds * rate) * channels, data = Buffer.alloc(n * 2);
  for (let i = 0; i < n; i++) data.writeInt16LE(Math.round(800 * Math.sin(i / 8)), i * 2);
  const h = Buffer.alloc(44);
  h.write('RIFF', 0); h.writeUInt32LE(36 + data.length, 4); h.write('WAVE', 8); h.write('fmt ', 12); h.writeUInt32LE(16, 16);
  h.writeUInt16LE(1, 20); h.writeUInt16LE(channels, 22); h.writeUInt32LE(rate, 24); h.writeUInt32LE(rate * channels * bits / 8, 28);
  h.writeUInt16LE(channels * bits / 8, 32); h.writeUInt16LE(bits, 34); h.write('data', 36); h.writeUInt32LE(data.length, 40);
  return Buffer.concat([h, data]);
}
const sample = (over = {}) => ({ id: 'sample-' + Math.random().toString(36).slice(2), at: Date.now(), reference: 'Text Marta that I will be late.',
  voice: 'whisper', place: 'hand', device: 'dev1', build: '0.10.0 (100)', model: 'Pixel 9a', draft: 'Text smart that I will be late.', fromDraft: true,
  vocabulary: [{ term: 'Marta', aliases: ['martha'] }], settings: { cloud: false, cleanup: true }, audio: wav(2.5).toString('base64'), ...over });

async function setup(t) {
  const dir = await mkdtemp(join(tmpdir(), 'still-samples-')); t.after(() => rm(dir, { recursive: true, force: true }));
  const data = await mkdtemp(join(tmpdir(), 'still-obs-')); t.after(() => rm(data, { recursive: true, force: true }));
  const server = createServer({ token, dataDir: data, samplesDir: join(dir, 'voice-samples') }); await new Promise(r => server.listen(0, '127.0.0.1', r));
  t.after(() => { server.close(); server.closeAllConnections(); });
  const call = async (method, body, auth = token, query = '') => {
    const res = await fetch(`http://127.0.0.1:${server.address().port}/v1/voice-samples${query}`, { method, headers: { Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
    return { status: res.status, body: await res.json() };
  };
  return { call, dir: join(dir, 'voice-samples'), data };
}

test('voice samples need the pairing token, like reports', async t => {
  const { call } = await setup(t);
  assert.equal((await call('POST', sample(), 'wrong-token-wrong-token-wrong-token')).status, 401);
  assert.equal((await call('GET', null, 'wrong-token-wrong-token-wrong-token')).status, 401);
});

test('a sample is stored as its raw WAV and a private sidecar, and listed', async t => {
  const { call, dir, data } = await setup(t);
  const s = sample(); const r = await call('POST', s);
  assert.equal(r.status, 200); assert.deepEqual(r.body, { id: s.id, duplicate: false, durationMs: 2500, count: 1 });
  assert.deepEqual(await readFile(join(dir, s.id + '.wav')), wav(2.5));
  const side = JSON.parse(await readFile(join(dir, s.id + '.json'), 'utf8'));
  assert.equal(side.reference, s.reference); assert.equal(side.voice, 'whisper'); assert.equal(side.place, 'hand'); assert.equal(side.durationMs, 2500);
  assert.equal(side.draft, s.draft); assert.equal(side.fromDraft, true); assert.deepEqual(side.vocabulary, s.vocabulary); assert.deepEqual(side.settings, { cloud: false, cleanup: true });
  assert.equal(side.audio, s.id + '.wav'); // The sidecar names the WAV beside it; it holds no audio.
  assert.equal((await stat(dir)).mode & 0o777, 0o700); assert.equal((await stat(join(dir, s.id + '.wav'))).mode & 0o777, 0o600);
  const list = await call('GET'); assert.equal(list.body.count, 1); assert.equal(list.body.samples[0].id, s.id);
  assert.deepEqual((await call('GET', null, token, '?summary=1')).body, { count: 1 });
  assert.equal((await call('POST', s)).body.duplicate, true); assert.equal((await call('GET')).body.count, 1);
  // Nothing about samples reaches diagnostics.
  const events = await readFile(join(data, 'events.json'), 'utf8').catch(() => '[]');
  assert.ok(!events.includes('voice-samples') && !events.includes('Marta'));
});

test('a sample made from a dictation keeps where it came from; a rehearsed one has no origin', async t => {
  const { call, dir } = await setup(t);
  const s = sample({ origin: { surface: 'report', tier: 'device', fallback: 'off', audio: 'raw', at: 1795424100000, extra: 'dropped' } });
  assert.equal((await call('POST', s)).status, 200);
  const side = JSON.parse(await readFile(join(dir, s.id + '.json'), 'utf8'));
  assert.deepEqual(side.origin, { surface: 'report', tier: 'device', fallback: 'off', audio: 'raw', at: 1795424100000 });
  const plain = sample(); await call('POST', plain);
  assert.equal(JSON.parse(await readFile(join(dir, plain.id + '.json'), 'utf8')).origin, undefined);
  for (const bad of [{ surface: 'elsewhere', tier: 'device', audio: 'raw' }, { surface: 'home', tier: 'tape', audio: 'raw' }, { surface: 'home', tier: 'cloud', audio: 'mp3' }, 'report']) {
    const r = await call('POST', sample({ origin: bad })); assert.equal(r.status, 400); assert.equal(r.body.error, 'Invalid origin.');
  }
});

test('samples are refused when invalid, too long or the wrong format', async t => {
  const { call } = await setup(t);
  const bad = [
    sample({ reference: '  ' }), sample({ voice: 'shout' }), sample({ place: 'pocket' }), sample({ id: '../x' }),
    sample({ audio: 'not base64!' }), sample({ audio: Buffer.from('hello').toString('base64') }),
    sample({ audio: wav(1, { rate: 44100 }).toString('base64') }), sample({ audio: wav(1, { channels: 2 }).toString('base64') }),
    sample({ audio: wav(0.2).toString('base64') }), sample({ audio: wav(MAX_SECONDS + 1).toString('base64') }),
  ];
  for (const s of bad) { const r = await call('POST', s); assert.equal(r.status, 400, JSON.stringify(r.body)); assert.ok(r.body.error); }
  assert.equal((await call('GET')).body.count, 0);
  assert.equal((await call('POST', sample({ audio: wav(120).toString('base64') }))).status, 200); // Two minutes fits.
});

test('wavDuration reads the data chunk after other chunks', () => {
  const plain = wav(1); const list = Buffer.alloc(12); list.write('LIST', 0); list.writeUInt32LE(4, 4); list.write('INFO', 8);
  const withList = Buffer.concat([plain.subarray(0, 36), list, plain.subarray(36)]);
  assert.equal(wavDuration(withList), 1000);
});
