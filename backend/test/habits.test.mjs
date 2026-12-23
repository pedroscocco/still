import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../server.mjs';
import { createGitHub, scriptSecret, localDay, dayAllowed, HabitValues } from '../habits.mjs';
// Recent days: the companion keeps values for 30 days, so fixed dates would age out.
const dayAgo = n => new Date(Date.now() - n * 86400000).toISOString().slice(0, 10), recent = dayAgo(2), before = dayAgo(3);

const token = 'test-only-token-01234567890123456789';
const noGitHub = { commits: async () => { throw new Error('GitHub must not be asked'); } };

async function setup(t, options = {}) {
  const dir = await mkdtemp(join(tmpdir(), 'still-habits-')); t.after(() => rm(dir, { recursive: true, force: true }));
  const habitsFile = join(dir, 'habits.json');
  const start = async () => {
    const server = createServer({ token, habitsFile, github: noGitHub, ...options }); await new Promise(r => server.listen(0, '127.0.0.1', r));
    t.after(() => { server.close(); server.closeAllConnections(); });
    return async (path, body, auth = token) => {
      const res = await fetch(`http://127.0.0.1:${server.address().port}${path}`, { method: body ? 'POST' : 'GET', headers: { Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
      return { status: res.status, body: await res.json() };
    };
  };
  return { call: await start(), start };
}

test('the script secret is an HMAC of the key under the pairing token (the phone derives the same)', () => {
  // Same vector as CompanionSourceTest on the phone.
  assert.equal(scriptSecret(token, 'pages'), '701c4d71f9282968447c50a43ef8310a77f68ff604ea66608e61143b1c79badd');
  assert.notEqual(scriptSecret(token, 'pages'), scriptSecret(token, 'pushups'));
});

test('a script sets a value with its key secret or the pairing token, and only for its own key', async t => {
  const { call } = await setup(t);
  const pages = scriptSecret(token, 'pages');
  assert.deepEqual((await call('/v1/habits/value', { key: 'pages', value: 12, day: recent }, pages)).body, { key: 'pages', day: recent, value: 12 });
  assert.equal((await call('/v1/habits/value', { key: 'pushups', value: 5, day: recent }, pages)).status, 401);
  assert.equal((await call('/v1/habits/value', { key: 'pages', value: 1 }, 'wrong')).status, 401);
  assert.equal((await call('/v1/habits/value', { key: 'pushups', value: '30', day: recent })).status, 200);
  // The secret never authorizes anything else.
  assert.equal((await call(`/v1/habits?days=${recent}&keys=pages`, null, pages)).status, 401);
  assert.equal((await call('/v1/health', null, pages)).status, 401);
  const read = (await call(`/v1/habits?days=${before},${recent}&tz=Europe/Lisbon&keys=pages,pushups,unknown`)).body;
  assert.deepEqual(read.values, { pages: { [recent]: 12 }, pushups: { [recent]: 30 } });
  assert.equal(read.github, undefined);
});

test('values default to the Mac’s day, are validated, and the latest one wins', async t => {
  const { call } = await setup(t);
  const today = localDay(Date.now(), Intl.DateTimeFormat().resolvedOptions().timeZone);
  assert.equal((await call('/v1/habits/value', { key: 'Pages', value: 12.7 })).body.day, today);
  await call('/v1/habits/value', { key: 'pages', value: 9 });
  assert.deepEqual((await call(`/v1/habits?days=${today}&keys=pages`)).body.values, { pages: { [today]: 9 } });
  for (const bad of [{ key: '../x', value: 1 }, { key: 'pages', value: -1 }, { key: 'pages', value: 'many' }, { key: 'pages', value: 2e6 }, { key: 'pages', value: 1, day: '18/11/2026' }, { key: 'pages' }])
    assert.equal((await call('/v1/habits/value', bad)).status, 400, JSON.stringify(bad));
  for (const q of ['days=', 'days=2026-11-18&tz=Mars/Base', 'days=2026-11-18&keys=../x', 'days=' + Array(8).fill(today).join(',')])
    assert.equal((await call('/v1/habits?' + q)).status, 400, q);
});

test('a day after tomorrow is refused, tomorrow is fine (a zone ahead of the Mac)', async t => {
  const { call } = await setup(t);
  const today = localDay(Date.now(), Intl.DateTimeFormat().resolvedOptions().timeZone), plus = n => new Date(Date.parse(today) + n * 86400000).toISOString().slice(0, 10);
  assert.equal((await call('/v1/habits/value', { key: 'pages', value: 1, day: plus(1) })).status, 200);
  const later = await call('/v1/habits/value', { key: 'pages', value: 1, day: plus(2) });
  assert.equal(later.status, 400); assert.match(later.body.error, /hasn’t come yet/);
  assert.equal((await call('/v1/habits/value', { key: 'pages', value: 1, day: '2999-01-01' })).status, 400);
  assert.equal((await call('/v1/habits/value', { key: 'pages', value: 1, day: plus(-3) })).status, 200);
  assert.ok(dayAllowed('2026-11-19', '2026-11-18')); assert.ok(!dayAllowed('2026-11-20', '2026-11-18')); assert.ok(dayAllowed('2026-11-01', '2026-11-18'));
});

test('keys named like Object’s own properties are plain keys', async t => {
  const { call, start } = await setup(t);
  const today = localDay(Date.now(), Intl.DateTimeFormat().resolvedOptions().timeZone);
  for (const key of ['constructor', 'tostring', 'valueof', 'hasownproperty']) assert.equal((await call('/v1/habits/value', { key, value: 4 })).status, 200, key);
  assert.equal(typeof Object.prototype.constructor, 'function'); assert.equal(Object[today], undefined, 'Object itself untouched');
  assert.deepEqual((await call(`/v1/habits?days=${today}&keys=constructor,pages`)).body.values, { constructor: { [today]: 4 } });
  const store = new HabitValues(null);
  assert.deepEqual(Object.keys(store.get(['constructor', 'toString'], [today])), []);
  const again = await start();
  assert.deepEqual((await again(`/v1/habits?days=${today}&keys=constructor`)).body.values, { constructor: { [today]: 4 } }, 'read back after a restart');
});

test('values survive a companion restart', async t => {
  const { call, start } = await setup(t);
  await call('/v1/habits/value', { key: 'pages', value: 3, day: recent });
  const again = await start();
  assert.deepEqual((await again(`/v1/habits?days=${recent}&keys=pages`)).body.values, { pages: { [recent]: 3 } });
});

// A fake api.github.com: the user, their events, repos and compares.
function fakeGitHub(routes, calls = []) {
  return async (url, init) => {
    assert.equal(init.headers.Authorization, 'Bearer gh-test-token');
    const path = url.replace('https://api.github.com', ''); calls.push(path);
    const body = routes[path.split('?')[0]];
    if (body === undefined) return new Response('{"message":"Not Found"}', { status: 404 });
    if (body instanceof Response) return body;
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
  };
}
const push = (at, repo, before, head, extra = {}) => ({ type: 'PushEvent', created_at: at, repo: { name: repo }, payload: { before, head, ...extra } });
const mine = sha => ({ sha, author: { login: 'Pedro' } });

test('GitHub commits are counted per local day of the phone, once each', async t => {
  const calls = [];
  const fetch = fakeGitHub({
    '/user': { login: 'pedro' },
    '/users/pedro/events': [
      push('2026-11-18T09:00:00Z', 'pedro/still', 'b1', 'b3'),
      { type: 'IssuesEvent', created_at: '2026-11-18T08:00:00Z' },
      push('2026-11-18T07:00:00Z', 'pedro/still', '0000000000000000000000000000000000000000', 'f2'),
      push('2026-11-17T23:30:00Z', 'pedro/notes', 'n0', 'n1'), // The 17th in Lisbon (UTC+0), already the 18th in Madrid (UTC+1).
      push('2026-11-16T12:00:00Z', 'pedro/old', 'o0', 'o1'),
    ],
    '/repos/pedro/still/compare/b1...b3': { commits: [mine('c2'), mine('c3'), { sha: 'x9', author: { login: 'my-second-account' } }] },
    '/repos/pedro/still': { default_branch: 'main' },
    '/repos/pedro/still/compare/main...f2': { commits: [mine('c1'), mine('c2')] }, // c2 later pushed to main too: counts once.
    '/repos/pedro/notes/compare/n0...n1': { commits: [mine('m1')] },
  }, calls);
  const github = createGitHub({ fetch, token: async () => 'gh-test-token' });
  const { call } = await setup(t, { github });
  const lisbon = (await call('/v1/habits?days=2026-11-17,2026-11-18&tz=Europe/Lisbon&github=1')).body.github;
  assert.deepEqual(lisbon, { counts: { '2026-11-17': 1, '2026-11-18': 4 } });
  const madrid = (await call('/v1/habits?days=2026-11-17,2026-11-18&tz=Europe/Madrid&github=1')).body.github;
  assert.deepEqual(madrid, { counts: { '2026-11-17': 0, '2026-11-18': 5 } });
  // A second ask within a minute is served from the cache.
  const before = calls.length; await call('/v1/habits?days=2026-11-17,2026-11-18&tz=Europe/Madrid&github=1');
  assert.equal(calls.length, before);
  assert.equal(calls.filter(c => c.includes('/compare/')).length, 3, 'compares are cached across zones');
});

test('older push payloads with a commit list are counted directly', async t => {
  const fetch = fakeGitHub({
    '/user': { login: 'pedro' },
    '/users/pedro/events': [push('2026-11-18T10:00:00Z', 'pedro/a', 'a0', 'a2', { commits: [{ sha: 'a1', distinct: true }, { sha: 'a2', distinct: true }, { sha: 'z', distinct: false }] })],
  });
  const { call } = await setup(t, { github: createGitHub({ fetch, token: async () => 'gh-test-token' }) });
  assert.deepEqual((await call('/v1/habits?days=2026-11-18&tz=UTC&github=1')).body.github, { counts: { '2026-11-18': 2 } });
});

test('GitHub problems come back as a showable note, not a failure', async t => {
  const signedOut = createGitHub({ fetch: () => assert.fail('no token, no request'), token: async () => '' });
  let { call } = await setup(t, { github: signedOut });
  let res = await call('/v1/habits?days=2026-11-18&tz=UTC&github=1&keys=pages');
  assert.equal(res.status, 200); assert.match(res.body.github.error, /gh auth login/); assert.deepEqual(res.body.values, {});
  const revoked = createGitHub({ fetch: async () => new Response('{}', { status: 401 }), token: async () => 'gh-test-token' });
  ({ call } = await setup(t, { github: revoked }));
  assert.match((await call('/v1/habits?days=2026-11-18&tz=UTC&github=1')).body.github.error, /gh auth login/);
  const offline = createGitHub({ fetch: async () => { throw new TypeError('fetch failed'); }, token: async () => 'gh-test-token' });
  ({ call } = await setup(t, { github: offline }));
  const note = (await call('/v1/habits?days=2026-11-18&tz=UTC&github=1')).body.github.error;
  assert.match(note, /can’t be reached/); assert.ok(!note.includes('gh-test-token'));
});
