import http from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { readFile, stat } from 'node:fs/promises';
import { createReadStream } from 'node:fs';
import { resolve, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { runCodex } from './runner.mjs';

const json = (res, status, body) => { res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }); res.end(JSON.stringify(body)); };
export function validateMessages(value) {
  if (!Array.isArray(value) || value.length < 1 || value.length > 40) throw new Error('Use between 1 and 40 messages.');
  let size = 0;
  for (const [i, m] of value.entries()) {
    if (!m || m.role !== (i % 2 === 0 ? 'user' : 'assistant') || typeof m.content !== 'string' || !m.content.trim() || m.content.length > 16000) throw new Error('Invalid conversation.');
    size += m.content.length;
  }
  if (value.at(-1).role !== 'user' || size > 48000) throw new Error('Conversation is too long. Start a new chat.');
  return value.map(({ role, content }) => ({ role, content }));
}
async function body(req) {
  let size = 0; const chunks = [];
  for await (const chunk of req) { size += chunk.length; if (size > 200000) throw new Error('Request too large.'); chunks.push(chunk); }
  return JSON.parse(Buffer.concat(chunks).toString());
}
export function createServer({ token, runner = runCodex, releaseDir, ttl = 3600000 } = {}) {
  if (!token || token.length < 32) throw new Error('A token of at least 32 characters is required.');
  const jobs = new Map(); let running = false;
  const expected = Buffer.from('Bearer '+token);
  const server = http.createServer(async (req, res) => {
    try {
      const auth = Buffer.from(req.headers.authorization || '');
      if (auth.length !== expected.length || !timingSafeEqual(auth, expected)) return json(res, 401, { error: 'Pair this phone with the companion service.' });
      const path = new URL(req.url, 'http://localhost').pathname;
      for (const [id, job] of jobs) if (job.status !== 'running' && Date.now() - job.created > ttl) jobs.delete(id);
      if (req.method === 'GET' && path === '/v1/health') return json(res, 200, { status: 'ok', version: '0.1.0', runner: 'codex' });
      if (req.method === 'POST' && path === '/v1/jobs') {
        let data, messages;
        try { data = await body(req); messages = validateMessages(data.messages); }
        catch (e) { return json(res, 400, { error: e.message }); }
        if (typeof data.id !== 'string' || !/^[a-f0-9-]{36}$/.test(data.id)) return json(res, 400, { error: 'Invalid request ID.' });
        const input = JSON.stringify(messages);
        if (jobs.has(data.id)) {
          const job = jobs.get(data.id);
          return json(res, job.input === input ? 200 : 409, job.input === input ? { id: data.id, status: job.status } : { error: 'Request ID already used.' });
        }
        if (running) return json(res, 429, { error: 'The assistant is busy. Try again shortly.' });
        if (jobs.size >= 100) return json(res, 429, { error: 'Session capacity reached. Try later.' });
        const controller = new AbortController();
        const job = { status: 'running', created: Date.now(), input, controller };
        jobs.set(data.id, job); running = true;
        Promise.resolve().then(() => runner(messages, { signal: controller.signal })).then(answer => {
          job.status = 'done'; job.answer = answer;
        }).catch(() => { job.status = 'failed'; job.error = 'Codex could not answer. Check login on the Mac, then retry.'; })
          .finally(() => { running = false; });
        return json(res, 202, { id: data.id, status: job.status });
      }
      if (req.method === 'GET' && path.startsWith('/v1/jobs/')) {
        const id = path.slice('/v1/jobs/'.length), job = jobs.get(id);
        return job ? json(res, 200, { id, status: job.status, answer: job.answer, error: job.error }) : json(res, 404, { error: 'Request expired or companion restarted. Retry your question.' });
      }
      if (req.method === 'GET' && (path === '/v1/update' || path === '/v1/update/apk')) {
        if (!releaseDir) return json(res, 404, { error: 'No update published yet.' });
        try {
          const manifest = JSON.parse(await readFile(join(releaseDir, 'latest.json'), 'utf8'));
          if (path === '/v1/update') return json(res, 200, manifest);
          const apk = join(releaseDir, 'still.apk'); const info = await stat(apk);
          res.writeHead(200, { 'Content-Type': 'application/vnd.android.package-archive', 'Content-Length': info.size, 'Cache-Control': 'no-store' });
          const stream = createReadStream(apk); stream.on('error', () => res.destroy()); res.on('close', () => stream.destroy()); stream.pipe(res); return;
        } catch { return json(res, 404, { error: 'No update published yet.' }); }
      }
      json(res, 404, { error: 'Not found.' });
    } catch { if (!res.headersSent) json(res, 500, { error: 'Companion service error.' }); else res.destroy(); }
  });
  server.requestTimeout = 15000; server.headersTimeout = 10000;
  server.on('close', () => { for (const job of jobs.values()) job.controller.abort(); });
  return server;
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const token = (await readFile(process.env.STILL_TOKEN_FILE || '.local/token', 'utf8')).trim();
  const server = createServer({ token, releaseDir: process.env.STILL_RELEASE_DIR || '.local/releases' });
  const port = Number(process.env.PORT || 9137);
  server.listen(port, '127.0.0.1', () => console.log(`Still companion listening on 127.0.0.1:${port}`));
  const stop = () => { server.close(); server.closeAllConnections(); };
  process.on('SIGTERM', stop); process.on('SIGINT', stop);
}
