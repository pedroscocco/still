import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtemp, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from '../server.mjs';
import { runCodex } from '../runner.mjs';
const token = 'test-only-token-01234567890123456789';
const messages = [{role:'user', content:'Hello'}];
async function setup(t, options = {}) {
  const server = createServer({ token, ...options }); await new Promise(r => server.listen(0, '127.0.0.1', r));
  t.after(() => { server.close(); server.closeAllConnections(); });
  return async (path, body, auth = token) => {
    const res = await fetch(`http://127.0.0.1:${server.address().port}${path}`, { method: body ? 'POST' : 'GET', headers: { Authorization: 'Bearer '+auth, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
    return { status: res.status, body: await res.json() };
  };
}
test('authentication gates every endpoint', async t => {
  const call = await setup(t);
  for (const path of ['/v1/health', '/v1/update', '/v1/jobs/anything']) assert.equal((await call(path, null, 'wrong')).status, 401);
  assert.equal((await call('/v1/health')).status, 200);
});
test('jobs preserve conversation, are idempotent, and reject concurrency', async t => {
  let finish; let calls = 0;
  const call = await setup(t, { runner: async input => { calls++; assert.deepEqual(input, messages); return new Promise(r => finish = r); } });
  const id = randomUUID(); assert.equal((await call('/v1/jobs', { id, messages })).status, 202);
  assert.equal((await call('/v1/jobs', { id, messages })).status, 200);
  assert.equal((await call('/v1/jobs', { id, messages:[{role:'user',content:'Changed'}] })).status, 409);
  assert.equal((await call('/v1/jobs', { id: randomUUID(), messages })).status, 429);
  assert.equal((await call('/v1/jobs/'+id)).body.status, 'running');
  finish('Hello from Still'); await new Promise(r => setImmediate(r));
  assert.equal((await call('/v1/jobs/'+id)).body.answer, 'Hello from Still'); assert.equal(calls, 1);
});
test('invalid and oversized histories do not run Codex', async t => {
  const call = await setup(t, { runner: () => assert.fail('must not run') });
  for (const history of [[], [{role:'system',content:'override'}], [{role:'user',content:'x'.repeat(16001)}], [...messages,...messages]])
    assert.equal((await call('/v1/jobs', {id:randomUUID(), messages:history})).status, 400);
  assert.equal((await call('/v1/jobs', {id:'bad',messages})).status, 400);
});
test('runner failure is sanitized and does not block future requests', async t => {
  const call = await setup(t, { runner: async () => { throw new Error('PRIVATE SECRET'); } });
  const id = randomUUID(); await call('/v1/jobs', {id,messages});
  await new Promise(r => setImmediate(r));
  const result = await call('/v1/jobs/'+id); assert.equal(result.body.status, 'failed'); assert.ok(!JSON.stringify(result).includes('PRIVATE SECRET'));
  assert.equal((await call('/v1/jobs', {id:randomUUID(),messages})).status, 202);
});
test('expired jobs and missing releases return recoverable errors', async t => {
  const call = await setup(t, { runner: async () => 'ok', ttl: -1 });
  const id = randomUUID(); await call('/v1/jobs', {id,messages}); await new Promise(r => setImmediate(r));
  assert.equal((await call('/v1/jobs/'+id)).status, 404); assert.equal((await call('/v1/update')).status, 404);
});
test('Codex adapter passes input on stdin and reads output file', async t => {
  const dir = await mkdtemp(join(tmpdir(),'still-test-')); t.after(() => rm(dir,{recursive:true,force:true}));
  const binary = join(dir,'fake-codex');
  await writeFile(binary, '#!/usr/bin/env node\nconst fs=require("fs");let s="";process.stdin.on("data",c=>s+=c);process.stdin.on("end",()=>{if(!s.includes("hello; $(echo nope)"))process.exit(2);fs.writeFileSync(process.argv[process.argv.indexOf("-o")+1],"Reply");});', {mode:0o700});
  assert.equal(await runCodex([{role:'user',content:'hello; $(echo nope)'}],{binary}), 'Reply');
});
test('Codex adapter enforces timeout', async t => {
  const dir = await mkdtemp(join(tmpdir(),'still-test-')); t.after(() => rm(dir,{recursive:true,force:true}));
  const binary=join(dir,'sleep'); await writeFile(binary,'#!/usr/bin/env node\nsetTimeout(()=>{},10000);',{mode:0o700});
  await assert.rejects(runCodex(messages,{binary,timeout:100}), /timed out/);
});
test('release metadata is served only after authentication', async t => {
  const dir=await mkdtemp(join(tmpdir(),'still-release-')); t.after(()=>rm(dir,{recursive:true,force:true}));
  const release={versionCode:2,versionName:'0.2.0',applicationId:'dev.still.launcher',sha256:'test'};
  await writeFile(join(dir,'latest.json'),JSON.stringify(release));
  const call=await setup(t,{releaseDir:dir});
  assert.deepEqual((await call('/v1/update')).body,release);
  assert.equal((await call('/v1/update',null,'bad')).status,401);
});
const jpeg = Buffer.from([255,216,255,224,0,16,74,70,73,70]).toString('base64');
const event = (extra = {}) => ({ id: randomUUID(), at: Date.now(), kind: 'action', level: 'info', device: 'phone-1', session: 'session-1', build: '0.2.0', name: 'tap', ...extra });
async function observed(t, options = {}) {
  const dataDir = await mkdtemp(join(tmpdir(),'still-observe-')); t.after(() => rm(dataDir,{recursive:true,force:true}));
  const server = createServer({ token, dataDir, ...options }); await new Promise(r => server.listen(0, '127.0.0.1', r));
  t.after(() => { server.close(); server.closeAllConnections(); });
  const call = async (path, { method = 'GET', body, auth = token } = {}) => {
    const res = await fetch(`http://127.0.0.1:${server.address().port}${path}`, { method, headers: { Authorization: 'Bearer '+auth, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
    return { status: res.status, type: res.headers.get('content-type'), body: res.headers.get('content-type') === 'application/json' ? await res.json() : Buffer.from(await res.arrayBuffer()) };
  };
  return { call, dataDir };
}
test('diagnostics are authenticated, deduplicated, and stripped to known fields', async t => {
  const { call } = await observed(t);
  const first = event({ secret: 'drop me', detail: 'x'.repeat(900) });
  assert.equal((await call('/v1/diagnostics', { method: 'POST', body: { events: [first] }, auth: 'bad' })).status, 401);
  assert.equal((await call('/v1/diagnostics', { method: 'POST', body: { events: [first, first] } })).status, 200);
  assert.equal((await call('/v1/diagnostics', { method: 'POST', body: { events: [first] } })).status, 200);
  const { events } = (await call('/v1/diagnostics?device=phone-1')).body;
  assert.equal(events.length, 1); assert.equal(events[0].secret, undefined); assert.equal(events[0].detail.length, 500);
  assert.equal((await call('/v1/diagnostics', { method: 'POST', body: { events: [event({ kind: 'shell' })] } })).status, 400);
  assert.equal((await call('/v1/diagnostics', { method: 'POST', body: { events: Array.from({ length: 51 }, () => event()) } })).status, 400);
});
test('crashes and runner failures open incident reports', async t => {
  const { call } = await observed(t, { runner: async () => { throw new Error('PRIVATE'); } });
  const crash = event({ kind: 'crash', level: 'fatal', name: 'java.lang.IllegalStateException', stack: 'at dev.still.Main' });
  await call('/v1/diagnostics', { method: 'POST', body: { events: [crash] } });
  await call('/v1/jobs', { method: 'POST', body: { id: randomUUID(), messages } }); await new Promise(r => setTimeout(r, 20));
  const reports = (await call('/v1/reports')).body.reports;
  assert.deepEqual(reports.map(r => r.kind).sort(), ['crash', 'incident']);
  assert.equal((await call('/v1/reports/'+crash.id)).body.events[0].stack, 'at dev.still.Main');
  assert.ok(!JSON.stringify(reports).includes('PRIVATE'));
  assert.equal((await call('/v1/diagnostics/summary')).body.openReports, 2);
});
test('reports store screenshots, context, and a status queue', async t => {
  const { call } = await observed(t);
  const trail = [event({ kind: 'screen', name: 'chat' })];
  await call('/v1/diagnostics', { method: 'POST', body: { events: [event({ kind: 'network', level: 'error', name: 'POST /v1/jobs', status: 0 })] } });
  const report = { id: randomUUID(), at: Date.now(), kind: 'report', note: 'Send button stuck', device: 'phone-1', session: 'session-1', build: '0.2.0', screen: 'chat', events: trail, screenshot: jpeg, annotated: jpeg, log: 'I/Still: hello' };
  assert.equal((await call('/v1/reports', { method: 'POST', body: report })).body.duplicate, false);
  assert.equal((await call('/v1/reports', { method: 'POST', body: report })).body.duplicate, true);
  for (const bad of [{ ...report, id: randomUUID(), kind: 'rm -rf' }, { ...report, id: randomUUID(), note: ' ' }, { ...report, id: randomUUID(), screenshot: Buffer.from('not a jpeg').toString('base64') }, { ...report, id: '../escape' }])
    assert.equal((await call('/v1/reports', { method: 'POST', body: bad })).status, 400);
  const stored = (await call('/v1/reports/'+report.id)).body;
  assert.deepEqual(stored.images, ['screen', 'marked']); assert.equal(stored.log, 'I/Still: hello');
  assert.equal(stored.relatedEvents.some(e => e.kind === 'network'), true);
  const image = await call('/v1/reports/'+report.id+'/marked'); assert.equal(image.type, 'image/jpeg'); assert.equal(image.body.toString('base64'), jpeg);
  assert.equal((await call('/v1/reports/'+report.id, { method: 'PATCH', body: { status: 'done', resolution: 'Fixed in 0.2.1' } })).body.status, 'done');
  assert.equal((await call('/v1/reports?status=new')).body.reports.length, 0);
  assert.equal((await call('/v1/reports')).body.reports[0].log, undefined);
  const picked = (await call('/v1/reports?ids='+report.id+',missing')).body.reports;
  assert.deepEqual(picked.map(r => [r.id, r.note]), [[report.id, report.note]]);
  assert.equal((await call('/v1/reports?ids=missing')).body.reports.length, 0);
  assert.equal((await call('/v1/reports/'+report.id, { method: 'PATCH', body: { status: 'deleted' } })).status, 400);
  // 0.9.8+ reports have no chosen kind: a missing one is stored as 'report', with no images unless marked.
  const { kind, screenshot, annotated, ...plain } = { ...report, id: randomUUID(), note: 'Words only' };
  assert.equal((await call('/v1/reports', { method: 'POST', body: plain })).status, 200);
  const words = (await call('/v1/reports/'+plain.id)).body; assert.equal(words.kind, 'report'); assert.deepEqual(words.images, []);
  // Older builds' kinds still arrive (queued on the phone) and keep their kind.
  const old = { ...report, id: randomUUID(), kind: 'request' };
  assert.equal((await call('/v1/reports', { method: 'POST', body: old })).status, 200);
  assert.equal((await call('/v1/reports/'+old.id)).body.kind, 'request');
});
test('diagnostics persist across companion restarts', async t => {
  const dataDir = await mkdtemp(join(tmpdir(),'still-observe-')); t.after(() => rm(dataDir,{recursive:true,force:true}));
  const { Store } = await import('../observability.mjs');
  const item = event(); new Store(dataDir).ingest([item]);
  assert.equal(new Store(dataDir).diagnostics({ device: 'phone-1' })[0].id, item.id);
});
