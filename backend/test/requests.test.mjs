import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtemp, rm, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../server.mjs';
import { RequestLog, normalizeText, similarity, sameTry, repeats } from '../requests.mjs';
const token = 'test-only-token-01234567890123456789';
const t0 = Date.now() - 3600000;
// Made-up requests for the tests; never real ones.
const req = (extra = {}) => ({ id: randomUUID(), at: t0, updatedAt: t0, device: 'phone-1', session: 's1', build: '0.9.3', mode: 'composer_typed', text: 'open the weather app', outcome: 'pending', ...extra });

async function serve(t) {
  const dataDir = await mkdtemp(join(tmpdir(), 'still-requests-')); t.after(() => rm(dataDir, { recursive: true, force: true }));
  const server = createServer({ token, dataDir }); await new Promise(r => server.listen(0, '127.0.0.1', r));
  t.after(() => { server.close(); server.closeAllConnections(); });
  const call = async (path, body, auth = token) => {
    const res = await fetch(`http://127.0.0.1:${server.address().port}${path}`, { method: body ? 'POST' : 'GET', headers: { Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
    return { status: res.status, body: await res.json() };
  };
  return { call, dataDir };
}

test('request records are authenticated, stripped to known fields, and the latest version wins', async t => {
  const { call, dataDir } = await serve(t);
  const sent = req({ secret: 'drop me', text: 'x'.repeat(3000) });
  assert.equal((await call('/v1/requests', { requests: [sent] }, 'wrong')).status, 401);
  assert.equal((await call('/v1/requests', { requests: [sent] })).status, 200);
  const done = { ...sent, outcome: 'action', action: 'open_app → org.example.weather', target: 'org.example.weather', updatedAt: t0 + 900, ms: 900 };
  const tail = { ...done, tailError: 'SocketException: Software caused connection abort', streamMs: 1400, updatedAt: t0 + 1400 };
  assert.equal((await call('/v1/requests', { requests: [tail, done] })).status, 200); // An older version arriving later doesn't win.
  const { requests } = (await call('/v1/requests')).body;
  assert.equal(requests.length, 1); assert.equal(requests[0].secret, undefined); assert.equal(requests[0].text.length, 2000);
  assert.equal(requests[0].outcome, 'action'); assert.equal(requests[0].tailError, tail.tailError);
  assert.equal(((await stat(join(dataDir, 'requests.json'))).mode & 0o777), 0o600);
  assert.equal((await call('/v1/requests', { requests: [req({ text: '  ' })] })).status, 400);
  assert.equal((await call('/v1/requests', { requests: [req({ id: '../x' })] })).status, 400);
  assert.equal((await call('/v1/requests', { requests: Array.from({ length: 51 }, () => req()) })).status, 400);
  assert.equal((await call('/v1/requests?since=' + (t0 + 1))).body.requests.length, 0);
});

test('request records persist across companion restarts', async t => {
  const dir = await mkdtemp(join(tmpdir(), 'still-requests-')); t.after(() => rm(dir, { recursive: true, force: true }));
  const r = req(); new RequestLog(dir).ingest([r]);
  assert.equal(new RequestLog(dir).list()[0].id, r.id);
});

test('text is compared without case, accents, punctuation or politeness', () => {
  assert.equal(normalizeText('Hey, can you OPEN Whatsápp please?'), 'open whatsapp');
  assert.equal(similarity('Open WhatsApp.', 'open whatsapp please'), 1);
  assert.ok(similarity('open whats app', 'open whatsapp') > 0.75);
  assert.ok(similarity('open whatsapp', 'what is the weather tomorrow') < 0.4);
});

test('same-try rule: near-identical words, the same action, or Try something else', () => {
  assert.ok(sameTry(req({ text: 'open the weather app' }), req({ text: 'Open weather app.' })));
  // Fairly close words and the same action both times: asked again because the action was wrong.
  const a = req({ text: 'play some jazz', action: 'play → org.example.music' }), b = req({ text: 'play jazz on the music app', action: 'play → org.example.music' });
  assert.ok(sameTry(a, b)); assert.ok(!sameTry(a, { ...b, action: 'play → org.example.video' }));
  assert.ok(sameTry(req({ text: 'a dog' }), req({ text: 'a dog', mode: 'retry', retryOf: 'open_app → org.example' })));
  assert.ok(!sameTry(req({ text: 'set a timer for ten minutes' }), req({ text: 'what time is it in Tokyo' })));
});

test('repeats group tries within the window on the same phone, with their outcomes', async t => {
  const m = 60000;
  const records = [
    req({ at: t0, text: 'Open WhatsApp', mode: 'home_listen', transcript: 'open whats app', outcome: 'error', error: 'Couldn’t reach ChatGPT.' }),
    req({ at: t0 + 1 * m, text: 'open whatsapp please', mode: 'home_listen', outcome: 'cancelled' }),
    req({ at: t0 + 2 * m, text: 'Open WhatsApp.', outcome: 'action', action: 'open_app → com.example.chat', tailError: 'SocketException: Software caused connection abort' }),
    req({ at: t0 + 2 * m + 5000, text: 'what is the weather tomorrow', outcome: 'answer', answerChars: 80 }), // Unrelated, in between.
    req({ at: t0 + 3 * m, device: 'phone-2', text: 'open whatsapp', outcome: 'error' }), // Another phone.
    req({ at: t0 + 30 * m, text: 'open whatsapp', outcome: 'action', action: 'open_app → com.example.chat' }), // Long after: a new request.
    req({ at: t0 + 40 * m, text: 'set a timer for 5 minutes', outcome: 'error' }),
    req({ at: t0 + 43 * m, text: 'set a timer for five minutes', outcome: 'error' }),
    req({ at: t0 + 47 * m, text: 'set timer 5 minutes', outcome: 'action', action: 'set_timer' }),
  ];
  const groups = repeats(records);
  assert.equal(groups.length, 2);
  const [timer, chat] = groups; // Newest first.
  assert.deepEqual(chat.requests.map(r => r.text), ['Open WhatsApp', 'open whatsapp please', 'Open WhatsApp.']);
  assert.equal(chat.tries, 3); assert.equal(chat.failedTries, 2); assert.equal(chat.ended, 'action open_app → com.example.chat');
  assert.equal(chat.requests[0].transcript, 'open whats app'); assert.equal(chat.requests[0].device, undefined);
  assert.equal(timer.tries, 3); // Each try is within 5 minutes of the one before, though the first and last are 7 apart.
  assert.equal(repeats(records, { window: 2 * 60000 }).length, 1); // A shorter window splits the timer tries.

  const { call } = await serve(t);
  assert.equal((await call('/v1/requests', { requests: records })).status, 200);
  const served = (await call('/v1/requests/repeats')).body.groups;
  assert.deepEqual(served.map(g => g.tries), [3, 3]);
});
