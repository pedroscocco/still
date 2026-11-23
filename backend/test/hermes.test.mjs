import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtemp, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../server.mjs';
import { checkConfig } from '../experiments/hermes.mjs';
import { createFakeHermes } from '../../scripts/fake-hermes.mjs';

const token = 'test-only-token-01234567890123456789', key = 'fake-hermes-key';
const listen = server => new Promise(r => server.listen(0, '127.0.0.1', () => r(server.address().port)));
async function setup(t, hermes) {
  const fake = createFakeHermes({ key }), port = await listen(fake.server);
  const dir = await mkdtemp(join(tmpdir(), 'still-hermes-'));
  const server = createServer({ token, dataDir: dir, experiments: { hermes: hermes === undefined ? { config: { url: `http://127.0.0.1:${port}`, key } } : hermes(port, dir) } });
  const base = `http://127.0.0.1:${await listen(server)}`;
  t.after(async () => { server.close(); server.closeAllConnections(); fake.server.close(); fake.server.closeAllConnections(); await rm(dir, { recursive: true, force: true }); });
  const call = (path, body, auth = token) => fetch(base + path, { method: body ? 'POST' : 'GET', headers: { Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
  const chat = async (body, auth) => { const r = await call('/v1/experiments/hermes/chat', body, auth); const text = await r.text(); return { status: r.status, type: r.headers.get('content-type'), lines: r.headers.get('content-type')?.includes('ndjson') ? text.trim().split('\n').map(l => JSON.parse(l)) : [], json: r.headers.get('content-type')?.includes('json') && !r.headers.get('content-type').includes('ndjson') ? JSON.parse(text) : null, text }; };
  return { call, chat, fake, dir };
}
const reply = lines => lines.filter(l => l.type === 'text').map(l => l.delta).join('');

test('the Hermes routes need the pairing token', async t => {
  const { call, chat, fake } = await setup(t);
  assert.equal((await call('/v1/experiments/hermes/health', null, 'wrong')).status, 401);
  assert.equal((await chat({ chat: randomUUID(), message: 'hi' }, 'wrong')).status, 401);
  assert.equal(fake.seen.length, 0);
});

test('a reply streams as NDJSON, one Hermes session per home chat', async t => {
  const { chat, fake } = await setup(t), id = randomUUID();
  const first = await chat({ chat: id, message: 'Hello' });
  assert.equal(first.status, 200); assert.match(first.type, /ndjson/);
  assert.equal(reply(first.lines), 'Hermes here. You said “Hello”.'); assert.deepEqual(first.lines.at(-1), { type: 'done' });
  const second = await chat({ chat: id, message: 'And again' });
  assert.match(reply(second.lines), /earlier you said “Hello”/);
  const other = await chat({ chat: randomUUID(), message: 'New chat' });
  assert.doesNotMatch(reply(other.lines), /earlier/);
  assert.equal(fake.seen[0].session, 'still-home-' + id); assert.equal(fake.seen[1].session, 'still-home-' + id);
  // Only the new message is sent (Hermes keeps the history), with Still's note layered as the system prompt.
  assert.deepEqual(fake.seen[1].body.messages.map(m => m.role), ['system', 'user']);
  assert.equal(fake.seen[1].body.stream, true);
});

test('tool progress shows only the tool name, never its arguments', async t => {
  const { chat } = await setup(t), r = await chat({ chat: randomUUID(), message: 'use a tool' });
  assert.deepEqual(r.lines.find(l => l.type === 'tool'), { type: 'tool', tool: 'terminal' });
  assert.ok(!r.text.includes('secret-dir'));
});

test('errors are clear and nothing falls back', async t => {
  const { chat } = await setup(t);
  const failed = await chat({ chat: randomUUID(), message: 'please fail' });
  assert.equal(failed.lines.at(-1).type, 'error'); assert.match(failed.lines.at(-1).error, /stopped before finishing/);
  const approval = await chat({ chat: randomUUID(), message: 'approve this' });
  assert.match(approval.lines.at(-1).error, /approval/);
  for (const bad of [{ chat: 'nope', message: 'hi' }, { chat: randomUUID(), message: '' }, { chat: randomUUID(), message: 'x'.repeat(8001) }])
    assert.equal((await chat(bad)).status, 400);
});

test('a missing config, a wrong key and a stopped Hermes each say so', async t => {
  const missing = await setup(t, (port, dir) => ({ file: join(dir, 'hermes.json') }));
  const r1 = await missing.chat({ chat: randomUUID(), message: 'hi' });
  assert.equal(r1.status, 503); assert.match(r1.json.error, /isn’t set up/);
  assert.equal((await missing.call('/v1/experiments/hermes/health')).status, 503);
  await writeFile(join(missing.dir, 'hermes.json'), JSON.stringify({ url: 'http://127.0.0.1:9', key: 'whatever-key' }), { mode: 0o600 }); // Read per request: no restart needed.
  const r2 = await missing.chat({ chat: randomUUID(), message: 'hi' });
  assert.equal(r2.status, 502); assert.match(r2.json.error, /isn’t answering/);

  const wrongKey = await setup(t, port => ({ config: { url: `http://127.0.0.1:${port}`, key: 'not-the-key' } }));
  const r3 = await wrongKey.chat({ chat: randomUUID(), message: 'hi' });
  assert.equal(r3.status, 502); assert.match(r3.json.error, /refused the companion’s key/); assert.ok(!r3.text.includes('not-the-key'));
  const health = await wrongKey.call('/v1/experiments/hermes/health');
  assert.equal(health.status, 502);
  const ok = await setup(t);
  assert.deepEqual(await (await ok.call('/v1/experiments/hermes/health')).json(), { status: 'ok', model: 'hermes-agent' });
});

test('long tool runs keep the phone’s connection alive', { timeout: 30000 }, async t => {
  const { chat } = await setup(t), r = await chat({ chat: randomUUID(), message: 'slow one' });
  assert.ok(r.lines.some(l => l.type === 'wait')); assert.equal(r.lines.at(-1).type, 'done');
});

test('Hermes must be on this Mac', () => {
  assert.throws(() => checkConfig({ url: 'http://example.com:8642', key: 'long-enough' }), /this Mac/);
  assert.throws(() => checkConfig({ url: 'https://127.0.0.1:8642', key: 'long-enough' }), /this Mac/);
  assert.throws(() => checkConfig({ key: 'x' }), /Invalid/);
  assert.equal(checkConfig({ key: 'long-enough' }).url, 'http://127.0.0.1:8642');
});

test('unknown experiments are not found', async t => {
  const { call } = await setup(t);
  assert.equal((await call('/v1/experiments/nothing/here')).status, 404);
});
