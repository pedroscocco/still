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
