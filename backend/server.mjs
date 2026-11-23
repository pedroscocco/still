import http from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { readFile, stat } from 'node:fs/promises';
import { createReadStream } from 'node:fs';
import { resolve, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { Store } from './observability.mjs';
import { RequestLog } from './requests.mjs';
import { VoiceSamples, MAX_BODY as SAMPLE_BODY } from './samples.mjs';
import { runCodex } from './runner.mjs';
import { createExperiments } from './experiments/index.mjs';
import { HabitValues, GitHubError, createGitHub, scriptSecret, localDay, macZone, validZone, dayAllowed, KEY, DAY, MAX_VALUE } from './habits.mjs';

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
async function body(req, max = 200000) {
  let size = 0; const chunks = [];
  for await (const chunk of req) { size += chunk.length; if (size > max) throw new Error('Request too large.'); chunks.push(chunk); }
  return JSON.parse(Buffer.concat(chunks).toString());
}
export function createServer({ token, runner = runCodex, releaseDir, dataDir, samplesDir, ttl = 3600000, habitsFile, github = createGitHub(), experiments = {} } = {}) {
  if (!token || token.length < 32) throw new Error('A token of at least 32 characters is required.');
  const store = dataDir ? new Store(dataDir) : null, requestLog = dataDir ? new RequestLog(dataDir) : null, samples = samplesDir ? new VoiceSamples(samplesDir) : null;
  const record = (...args) => { try { store?.record(...args); } catch { console.error("Diagnostic storage failed."); } };
  const jobs = new Map(); let running = false;
  const expected = Buffer.from('Bearer '+token);
  const values = new HabitValues(habitsFile);
  const modules = createExperiments(experiments); // Experiments hook (see experiments/index.mjs).
  const bearer = (header, secret) => { const a = Buffer.from(header || ''), b = Buffer.from('Bearer '+secret); return a.length === b.length && timingSafeEqual(a, b); };
  const server = http.createServer(async (req, res) => {
    try {
      const auth = Buffer.from(req.headers.authorization || '');
      const url = new URL(req.url, 'http://localhost'), path = url.pathname;
      const paired = auth.length === expected.length && timingSafeEqual(auth, expected);
      // A script may set one habit value with that key's own secret (scriptSecret) instead of the pairing token.
      if (req.method === 'POST' && path === '/v1/habits/value') return setValue(req, res, paired);
      if (!paired) return json(res, 401, { error: 'Pair this phone with the companion service.' });
      const started=Date.now();
      // Successful GETs are mostly chat polling; keep the trail to writes and failures.
      if (!path.startsWith('/v1/diagnostics') && !path.startsWith('/v1/reports') && !path.startsWith('/v1/requests') && !path.startsWith('/v1/voice-samples')) res.on('finish',()=>{ if(req.method!=='GET'||res.statusCode>=400) record('server_request',res.statusCode>=400?'error':'info',req.method+' '+path.replace(/\/v1\/jobs\/[^/]+/, '/v1/jobs/:id'),{status:res.statusCode,durationMs:Date.now()-started,requestId:typeof req.headers['x-still-request-id']==='string'?req.headers['x-still-request-id'].slice(0,80):''}); });
      // The assistant request log (see requests.mjs): what was asked, with its text, for finding repeated tries.
      if (requestLog && path.startsWith('/v1/requests')) {
        try {
          const since = Number(url.searchParams.get('since') || 0);
          if (req.method === 'POST' && path === '/v1/requests') return json(res, 200, requestLog.ingest((await body(req, 600000)).requests));
          if (req.method === 'GET' && path === '/v1/requests') return json(res, 200, { requests: requestLog.list({ since, device: url.searchParams.get('device') }) });
          if (req.method === 'GET' && path === '/v1/requests/repeats') return json(res, 200, { groups: requestLog.repeats({ since, window: Number(url.searchParams.get('window')) || undefined }) });
          return json(res, 404, { error: 'Not found.' });
        } catch (e) { return e?.code ? json(res, 503, { error: 'Request log unavailable on the Mac.' }) : json(res, 400, { error: 'Invalid request log payload.' }); }
      }
      // Voice samples for the dictation benchmark (see samples.mjs). Private audio and words: never recorded in diagnostics.
      if (samples && path === '/v1/voice-samples') {
        try {
          if (req.method === 'POST') return json(res, 200, samples.add(await body(req, SAMPLE_BODY)));
          if (req.method === 'GET' && url.searchParams.has('summary')) return json(res, 200, { count: samples.count() }); // The phone's page: just the count.
          if (req.method === 'GET') { const list = samples.list(); return json(res, 200, { count: list.length, samples: list }); }
          return json(res, 404, { error: 'Not found.' });
        } catch (e) {
          if (e?.message === 'Request too large.') return json(res, 413, { error: 'Samples can be two minutes at most.' });
          return e?.code ? json(res, 503, { error: 'Couldn’t save the sample on the Mac.' }) : json(res, 400, { error: e?.invalid ? e.message : 'Invalid voice sample.' });
        }
      }
      if (store && (path.startsWith('/v1/diagnostics') || path.startsWith('/v1/reports'))) {
        try {
          if(req.method==='POST'&&path==='/v1/diagnostics') return json(res,200,store.ingest((await body(req,600000)).events));
          if(req.method==='GET'&&path==='/v1/diagnostics') return json(res,200,{events:store.diagnostics({device:url.searchParams.get('device'),session:url.searchParams.get('session'),after:Number(url.searchParams.get('after')||0)})});
          if(req.method==='GET'&&path==='/v1/diagnostics/summary') return json(res,200,store.summary());
          if(req.method==='POST'&&path==='/v1/reports') return json(res,200,store.report(await body(req,6200000)));
          if(req.method==='GET'&&path==='/v1/reports') {
            // ?ids=a,b: just those reports (the phone's What's new card quotes the ones a change fixed).
            const ids=url.searchParams.has('ids')?new Set(url.searchParams.get('ids').split(',').slice(0,50)):null;
            return json(res,200,{reports:store.list(url.searchParams.get('status')).filter(r=>!ids||ids.has(r.id))});
          }
          const match=path.match(/^\/v1\/reports\/([a-zA-Z0-9_-]{1,80})(?:\/(screen|marked))?$/);
          if(match) {
            if(req.method==='PATCH'&&!match[2]) { const update=await body(req);const report=store.update(match[1],update.status,update.resolution);return json(res,report?200:404,report||{error:'Report not found.'}); }
            if(req.method==='GET') {
              const report=store.get(match[1]);if(!report)return json(res,404,{error:'Report not found.'});
              if(!match[2])return json(res,200,report);
              if(!report.images.includes(match[2]))return json(res,404,{error:'Image not found.'});
              const bytes=await readFile(join(report.folder,match[2]+'.jpg'));res.writeHead(200,{'Content-Type':'image/jpeg','Cache-Control':'no-store'});res.end(bytes);return;
            }
          }
          return json(res,404,{error:'Not found.'});
        } catch (e) { return e?.code ? json(res,503,{error:'Report storage unavailable on the Mac. The phone keeps unsent reports.'}) : json(res,400,{error:'Invalid report or diagnostics payload.'}); }
      }
      // Experiments hook: each experiment owns /v1/experiments/<id>/… (see docs/implementation.md#experiments).
      const experiment = path.match(/^\/v1\/experiments\/([a-z0-9-]+)\//);
      if (experiment) { const m = modules.find(e => e.id === experiment[1]); return m ? m.handle(req, res, { path, url, record }) : json(res, 404, { error: 'Not found.' }); }
      for (const [id, job] of jobs) if (job.status !== 'running' && Date.now() - job.created > ttl) jobs.delete(id);
      if (req.method === 'GET' && path === '/v1/habits') return habitsToday(url, res);
      if (req.method === 'GET' && path === '/v1/health') return json(res, 200, { status: 'ok', version: '0.3.0', runner: 'codex' });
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
        jobs.set(data.id, job); running = true; record('runner','info','query_started',{requestId:data.id});
        Promise.resolve().then(() => runner(messages, { signal: controller.signal })).then(answer => {
          job.status = 'done'; job.answer = answer; record('runner','info','query_completed',{requestId:data.id,durationMs:Date.now()-job.created});
        }).catch(() => { record('runner','error','query_failed',{requestId:data.id,durationMs:Date.now()-job.created}); job.status = 'failed'; job.error = 'Codex could not answer. Check login on the Mac, then retry.'; })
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
  async function setValue(req, res, paired) {
    let data; try { data = await body(req, 2000); } catch { return json(res, 400, { error: 'Send JSON like {"key":"pages","value":12}.' }); }
    const key = typeof data?.key === 'string' ? data.key.trim().toLowerCase() : '';
    if (!KEY.test(key)) return json(res, 400, { error: 'Use a key of lowercase letters, digits, - or _ (up to 40).' });
    if (!paired && !bearer(req.headers.authorization, scriptSecret(token, key))) return json(res, 401, { error: 'Use the line from the habit’s settings on the phone.' });
    const value = typeof data.value === 'string' && data.value.trim() !== '' ? Number(data.value) : data.value;
    if (typeof value !== 'number' || !Number.isFinite(value) || value < 0 || value > MAX_VALUE) return json(res, 400, { error: 'Send a value between 0 and ' + MAX_VALUE + '.' });
    const today = localDay(Date.now(), macZone()), day = data.day ?? today;
    if (typeof day !== 'string' || !DAY.test(day) || Number.isNaN(Date.parse(day))) return json(res, 400, { error: 'Send the day as yyyy-MM-dd, or leave it out for today.' });
    if (!dayAllowed(day, today)) return json(res, 400, { error: 'That day hasn’t come yet. Send today or an earlier day.' });
    try { values.set(key, day, Math.floor(value)); } catch (e) { return json(res, e.code ? 503 : 400, { error: e.code ? 'Could not save the value on the Mac.' : e.message }); }
    return json(res, 200, { key, day, value: Math.floor(value) });
  }
  // GET /v1/habits?days=yyyy-MM-dd,…&tz=Area/City&keys=a,b&github=1: script values for those keys and days, and
  // GitHub commits per day in the phone's zone ({counts} or a showable {error}).
  async function habitsToday(url, res) {
    const days = (url.searchParams.get('days') || '').split(',').filter(Boolean), tz = url.searchParams.get('tz') || macZone();
    const keys = (url.searchParams.get('keys') || '').split(',').filter(Boolean);
    if (!days.length || days.length > 7 || !days.every(d => DAY.test(d)) || keys.length > 50 || !keys.every(k => KEY.test(k)) || !validZone(tz))
      return json(res, 400, { error: 'Invalid habits query.' });
    const out = { days, values: values.get(keys, days) };
    if (url.searchParams.get('github') === '1') {
      try { out.github = { counts: await github.commits(days, tz) }; }
      catch (e) { out.github = { error: e instanceof GitHubError ? e.message : 'Couldn’t count GitHub commits on the Mac.' }; }
    }
    return json(res, 200, out);
  }
  server.requestTimeout = 60000; // Reports with screenshots can be slow on mobile networks. server.headersTimeout = 10000;
  server.on('close', () => { for (const job of jobs.values()) job.controller.abort(); });
  return server;
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const token = (await readFile(process.env.STILL_TOKEN_FILE || '.local/token', 'utf8')).trim();
  const server = createServer({ token, releaseDir: process.env.STILL_RELEASE_DIR || '.local/releases', dataDir: process.env.STILL_DATA_DIR || '.local/observability', samplesDir: process.env.STILL_SAMPLES_DIR || '.local/voice-samples', habitsFile: process.env.STILL_HABITS_FILE || '.local/habits.json', experiments: { hermes: { file: process.env.STILL_HERMES_FILE || '.local/hermes.json' } } });
  const port = Number(process.env.PORT || 9137);
  server.listen(port, '127.0.0.1', () => console.log(`Still companion listening on 127.0.0.1:${port}`));
  const stop = () => { server.close(); server.closeAllConnections(); };
  process.on('SIGTERM', stop); process.on('SIGINT', stop);
}
