import test from 'node:test';
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { createServer } from 'node:http';
import { mkdtemp, mkdir, writeFile, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { promisify } from 'node:util';
const script = new URL('../../scripts/report-heartbeat.mjs', import.meta.url).pathname;
const run = (root, ...args) => promisify(execFile)(process.execPath, [script, ...args], { env: { ...process.env, STILL_ROOT: root } })
  .then(r => ({ code: 0, out: r.stdout }), e => ({ code: e.code, out: e.stdout }));

async function setup(t) {
  const root = await mkdtemp(join(tmpdir(), 'still-heartbeat-')); t.after(() => rm(root, { recursive: true, force: true }));
  const posts = []; let reply = 200;
  const server = createServer((req, res) => { let b = ''; req.on('data', c => b += c); req.on('end', () => { posts.push({ path: req.url, body: JSON.parse(b) }); res.writeHead(reply).end(); }); });
  await new Promise(r => server.listen(0, '127.0.0.1', r)); t.after(() => server.close());
  const url = `http://127.0.0.1:${server.address().port}/hook?token=secret-token-value`;
  const report = async (id, status) => { await mkdir(join(root, '.local/observability/reports', id), { recursive: true }); await writeFile(join(root, '.local/observability/reports', id, 'report.json'), JSON.stringify({ id, status, note: 'private note' })); };
  return { root, posts, url, report, setReply: s => reply = s, hook: () => mkdir(join(root, '.local'), { recursive: true }).then(() => writeFile(join(root, '.local/reports-webhook-url'), url + '\n')) };
}

test('a quiet inbox does no network work, even without a webhook', async t => {
  const { root, posts, report } = await setup(t);
  assert.equal((await run(root)).code, 0);
  await report('report-done-1', 'done');
  const r = await run(root, '--dry-run'); assert.equal(r.code, 0); assert.match(r.out, /nothing to send \(0 new/);
  assert.equal(posts.length, 0);
});

test('new reports are announced once, then again after an hour', async t => {
  const { root, posts, report, hook } = await setup(t);
  await report('report-aaaa-1', 'new'); await report('report-bbbb-2', 'in_progress');
  assert.equal((await run(root)).code, 1, 'missing webhook is an error'); assert.equal(posts.length, 0);
  await hook();
  const dry = await run(root, '--dry-run'); assert.match(dry.out, /would announce 1 new.*"reports":\["report-aaaa-1"\]/); assert.equal(posts.length, 0);
  const first = await run(root); assert.equal(first.code, 0);
  assert.deepEqual(posts.map(p => p.body), [{ event: 'still.reports.new', count: 1, reports: ['report-aaaa-1'] }]);
  for (const out of [dry.out, first.out]) { assert.doesNotMatch(out, /secret-token-value|127\.0\.0\.1|private note/); }
  await run(root); assert.equal(posts.length, 1, 'not re-sent within the hour');
  await report('report-cccc-3', 'new'); await run(root);
  assert.deepEqual(posts[1].body.reports, ['report-aaaa-1', 'report-cccc-3']);
  const state = join(root, '.local/state/report-heartbeat.json');
  const sent = JSON.parse(await readFile(state, 'utf8')).sent;
  await writeFile(state, JSON.stringify({ sent: { ...sent, 'report-aaaa-1': Date.now() - 3601_000 } }));
  await run(root); assert.equal(posts.length, 3, 'stale announcement is repeated');
  await report('report-aaaa-1', 'done'); await report('report-cccc-3', 'done'); await run(root);
  assert.deepEqual(JSON.parse(await readFile(state, 'utf8')).sent, {}, 'handled reports are forgotten');
  assert.equal(posts.length, 3);
});

test('a failed ping is retried next beat and never prints the URL', async t => {
  const { root, posts, report, hook, setReply } = await setup(t);
  await hook(); await report('report-aaaa-1', 'new'); setReply(500);
  const r = await run(root); assert.equal(r.code, 1); assert.match(r.out, /returned 500, will retry/); assert.doesNotMatch(r.out, /secret-token-value/);
  setReply(200); await run(root); assert.equal(posts.length, 2);
  const closed = createServer(); await new Promise(r => closed.listen(0, '127.0.0.1', r)); const port = closed.address().port; closed.close();
  await writeFile(join(root, '.local/reports-webhook-url'), `http://127.0.0.1:${port}/hook?token=secret-token-value`);
  await report('report-dddd-4', 'new');
  const down = await run(root); assert.equal(down.code, 1); assert.match(down.out, /ping failed \(ECONNREFUSED\)/); assert.doesNotMatch(down.out, /secret-token-value/);
});
