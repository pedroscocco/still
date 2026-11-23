// Experiment "Hermes from home": the phone's home chat, proxied to Pedro's Hermes agent (hermes-agent's API server,
// OpenAI-compatible, on this Mac's loopback). See docs/implementation.md#hermes-from-home.
//
//   GET  /v1/experiments/hermes/health   → { status: "ok", model } once Hermes accepts the companion's key
//   POST /v1/experiments/hermes/chat     { chat: "<uuid>", message } → NDJSON lines:
//        {"type":"text","delta":"…"} | {"type":"tool","tool":"terminal"} | {"type":"wait"} | {"type":"done"} | {"type":"error","error":"…"}
//
// One Hermes session per home chat: X-Hermes-Session-Id "still-home-<chat>", so Hermes keeps the history and the
// phone sends only the new message. The key lives only in .local/hermes.json (mode 600) and is never logged or sent
// to the phone. Hermes replies are text for the chat; nothing here turns them into anything else.
import { readFileSync } from 'node:fs';

export const MAX_MESSAGE = 8000;
const CHAT = /^[a-f0-9-]{36}$/;
const TIMEOUT = 10 * 60000, KEEPALIVE = 10000;
const SYSTEM = 'This message comes from the home screen of Still, the minimalist launcher on Pedro’s phone, by voice or typing. '
  + 'Your reply is shown there as plain text: keep it short (a few sentences), no markdown tables or headings. '
  + 'The phone only shows text; it cannot run anything you write.';
const json = (res, status, body) => { res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }); res.end(JSON.stringify(body)); };
const NOT_SET_UP = 'Hermes isn’t set up on the Mac yet (no .local/hermes.json). See docs/implementation.md#hermes-from-home.';
const NOT_RUNNING = 'Hermes isn’t answering on the Mac. Is its gateway running with the API server on?';
const REFUSED = 'Hermes refused the companion’s key. Check API_SERVER_KEY matches .local/hermes.json.';

/** {url, key, model} from the companion's private config, or null when there is none. Only loopback HTTP is allowed. */
export function loadConfig(file) {
  let raw; try { raw = JSON.parse(readFileSync(file, 'utf8')); } catch (e) { if (e.code === 'ENOENT') return null; throw new Error('Invalid .local/hermes.json.'); }
  return checkConfig(raw);
}
export function checkConfig(raw) {
  if (!raw || typeof raw.key !== 'string' || raw.key.length < 8) throw new Error('Invalid .local/hermes.json.');
  const url = new URL(typeof raw.url === 'string' ? raw.url : 'http://127.0.0.1:8642');
  if (url.protocol !== 'http:' || !['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname)) throw new Error('Hermes must be on this Mac (http://127.0.0.1:<port>).');
  return { url: url.origin, key: raw.key, model: typeof raw.model === 'string' && raw.model ? raw.model : 'hermes-agent' };
}

async function body(req, max) {
  let size = 0; const chunks = [];
  for await (const chunk of req) { size += chunk.length; if (size > max) throw new Error('Request too large.'); chunks.push(chunk); }
  return JSON.parse(Buffer.concat(chunks).toString());
}

export function hermes({ file = '.local/hermes.json', config, fetch: get = globalThis.fetch } = {}) {
  const active = new Set();
  const settings = () => config ? checkConfig(config) : loadConfig(file); // Read per request: setting it up needs no restart.
  const failed = status => status === 401 || status === 403 ? REFUSED : status === 429 ? 'Hermes is busy with other work. Try again shortly.' : 'Hermes couldn’t answer (' + status + ').';

  async function health(res) {
    let c; try { c = settings(); } catch (e) { return json(res, 503, { error: e.message }); }
    if (!c) return json(res, 503, { error: NOT_SET_UP });
    try {
      const r = await get(c.url + '/v1/models', { headers: { Authorization: 'Bearer ' + c.key }, signal: AbortSignal.timeout(5000) });
      await r.body?.cancel();
      return r.ok ? json(res, 200, { status: 'ok', model: c.model }) : json(res, 502, { error: failed(r.status) });
    } catch { return json(res, 502, { error: NOT_RUNNING }); }
  }

  async function chat(req, res, record) {
    let data; try { data = await body(req, 40000); } catch { return json(res, 400, { error: 'Send {"chat":"<uuid>","message":"…"}.' }); }
    const message = typeof data?.message === 'string' ? data.message.trim() : '';
    if (typeof data?.chat !== 'string' || !CHAT.test(data.chat)) return json(res, 400, { error: 'Invalid chat ID.' });
    if (!message || message.length > MAX_MESSAGE) return json(res, 400, { error: 'Messages can be up to ' + MAX_MESSAGE + ' characters.' });
    let c; try { c = settings(); } catch (e) { return json(res, 503, { error: e.message }); }
    if (!c) return json(res, 503, { error: NOT_SET_UP });
    if (active.has(data.chat)) return json(res, 409, { error: 'Hermes is still answering the last message.' });
    active.add(data.chat);
    const abort = new AbortController(), timer = setTimeout(() => abort.abort(), TIMEOUT);
    let finished = false; res.on('close', () => { if (!finished) abort.abort(); }); // The phone went away: Hermes interrupts the turn.
    let last = Date.now(), beat;
    const line = value => { last = Date.now(); res.write(JSON.stringify(value) + '\n'); };
    const fail = (why, shown) => { record('server_request', 'warning', 'exp_hermes_failed', { detail: why }); if (res.headersSent) line({ type: 'error', error: shown }); else json(res, 502, { error: shown }); };
    try {
      let r;
      try {
        r = await get(c.url + '/v1/chat/completions', { method: 'POST', signal: abort.signal,
          headers: { Authorization: 'Bearer ' + c.key, 'Content-Type': 'application/json', 'X-Hermes-Session-Id': 'still-home-' + data.chat },
          body: JSON.stringify({ model: c.model, stream: true, messages: [{ role: 'system', content: SYSTEM }, { role: 'user', content: message }] }) });
      } catch { return fail('unreachable', NOT_RUNNING); }
      if (!r.ok) { await r.body?.cancel().catch(() => {}); record('server_request', 'warning', 'exp_hermes_failed', { status: r.status, detail: 'status' }); return json(res, r.status === 429 ? 429 : 502, { error: failed(r.status) }); }
      res.writeHead(200, { 'Content-Type': 'application/x-ndjson', 'Cache-Control': 'no-store' });
      beat = setInterval(() => { if (Date.now() - last >= KEEPALIVE) line({ type: 'wait' }); }, 1000); // Keeps the phone's read timeout from firing while Hermes uses tools.
      const decoder = new TextDecoder(); let buffer = '', done = false;
      const event = block => {
        let name = 'message', payload = '';
        for (const l of block.split('\n')) { if (l.startsWith('event:')) name = l.slice(6).trim(); else if (l.startsWith('data:')) payload += l.slice(5).trim(); } // ':' comments are keepalives.
        if (!payload) return;
        if (payload === '[DONE]') { done ||= true; return; }
        let value; try { value = JSON.parse(payload); } catch { return; }
        if (name === 'hermes.tool.progress') { if (value.status === 'running' && typeof value.tool === 'string') line({ type: 'tool', tool: value.tool.slice(0, 40) }); return; } // The tool's name only, never its arguments.
        if (name === 'approval.request') { done ||= 'approval'; return; }
        if (name !== 'message') return; // hermes.status and future events: not shown.
        const choice = value.choices?.[0]; const delta = choice?.delta?.content;
        if (typeof delta === 'string' && delta) line({ type: 'text', delta });
        if (choice?.finish_reason && !['stop', 'length'].includes(choice.finish_reason)) done ||= 'error:' + choice.finish_reason;
      };
      for await (const chunk of r.body) {
        buffer += decoder.decode(chunk, { stream: true }).replace(/\r\n/g, '\n');
        let at; while ((at = buffer.indexOf('\n\n')) >= 0) { event(buffer.slice(0, at)); buffer = buffer.slice(at + 2); }
        if (done) break;
      }
      if (done === true) { line({ type: 'done' }); return; }
      abort.abort(); // An approval asked for, or an error reported: stop the turn.
      if (done === 'approval') return fail('approval', 'Hermes wants approval for a command, which can’t be given from the phone. Ask it another way, or approve it on the Mac.');
      if (typeof done === 'string') return fail(done, 'Hermes stopped before finishing (' + done.slice(6) + ').');
      return fail('cut', 'Hermes’s reply was cut off. Try again.');
    } catch { if (!abort.signal.aborted || !res.destroyed) fail('stream', 'Hermes’s reply was cut off. Try again.'); }
    finally { finished = true; clearTimeout(timer); clearInterval(beat); active.delete(data.chat); if (!res.writableEnded) res.end(); }
  }

  return {
    id: 'hermes',
    async handle(req, res, { path, record }) {
      if (req.method === 'GET' && path === '/v1/experiments/hermes/health') return health(res);
      if (req.method === 'POST' && path === '/v1/experiments/hermes/chat') return chat(req, res, record);
      return json(res, 404, { error: 'Not found.' });
    },
  };
}
