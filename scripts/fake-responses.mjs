import http from 'node:http';
// Test double for the ChatGPT Responses stream, used by scripts/smoke-android.py with debug builds only.
import { writeFileSync } from 'node:fs';
const port = Number(process.env.PORT || 9150), log = process.env.FAKE_LOG || '/tmp/still-fake-last.json';
const sse = (res, events) => { res.writeHead(200, { 'Content-Type': 'text/event-stream' }); let i = 0;
  const next = () => { if (i >= events.length) return res.end(); res.write('data: ' + JSON.stringify(events[i++]) + '\n\n'); setTimeout(next, 120); }; next(); };
// Fake of ChatGPT's dictation endpoint (ChatGpt.transcribe, Transcribe.java). It can't hear, so the reply is set by
// POST /fake/transcribe-mode with one of: ok, slow, 429, 500, long, garbage. Each upload is described in TRANSCRIBE_LOG.
let transcribeMode = 'ok';
const transcribeLog = process.env.TRANSCRIBE_LOG || log.replace(/(\.json)?$/, '-transcribe.json');
const transcribe = (req, res, raw) => {
  const boundary = (/boundary=(.+)$/.exec(req.headers['content-type'] || '') || [])[1];
  if (req.headers.authorization !== 'Bearer debug' || req.headers['chatgpt-account-id'] !== 'debug') { res.writeHead(401); return res.end('{}'); }
  const text = raw.toString('latin1'), head = text.indexOf('\r\n\r\n'), end = text.lastIndexOf(`\r\n--${boundary}--\r\n`);
  const part = boundary && text.startsWith(`--${boundary}\r\n`) && head > 0 && end > head ? text.slice(0, head) : '';
  const field = /Content-Disposition: form-data; name="file"; filename="audio\.(\w+)"\r\nContent-Type: (audio\/[\w-]+)$/.exec(part);
  if (!field) { res.writeHead(400, { 'Content-Type': 'application/json' }); return res.end('{"error":"bad multipart"}'); }
  const audio = raw.subarray(head + 4, end);
  const container = audio.subarray(4, 8).toString('latin1') === 'ftyp' ? 'mp4' : audio.subarray(0, 4).toString('latin1') === 'RIFF' ? 'wav' : 'unknown';
  writeFileSync(transcribeLog, JSON.stringify({ headers: req.headers, extension: field[1], mime: field[2], bytes: audio.length, container, mode: transcribeMode }, null, 2));
  const reply = (status, body, delay = 300) => setTimeout(() => { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(typeof body === 'string' ? body : JSON.stringify(body)); }, delay);
  switch (transcribeMode) {
    case 'slow': return reply(200, { text: 'Too late.' }, 8000);
    case '429': return reply(429, { detail: 'Too many requests' });
    case '500': return reply(500, { detail: 'Internal error' });
    case 'long': return reply(200, { text: 'Lorem ipsum dolor sit amet. '.repeat(40) });
    case 'garbage': return reply(200, '<html>not json</html>');
    default: return reply(200, { text: 'Play some jazz on Spotify, please.' });
  }
};
http.createServer((req, res) => {
  const chunks = []; req.on('data', c => chunks.push(c)); req.on('end', () => {
    const raw = Buffer.concat(chunks), body = raw.toString('utf8');
    if (req.url === '/fake/transcribe-mode') { transcribeMode = body.trim(); res.writeHead(204); return res.end(); }
    if (req.url === '/backend-api/transcribe') return transcribe(req, res, raw);
    const json = JSON.parse(body); writeFileSync(log, JSON.stringify({ headers: req.headers, body: json }, null, 2));
    const prompt = json.input[0].content[0].text;
    if (String(json.prompt_cache_key || '').startsWith('still-catchup')) { // Catch-up's sorting (CatchupSort.java): a canned JSON reply from simple cues.
      const data = JSON.parse(prompt), items = [], chats = [];
      const all = data.chats.flatMap(c => c.items.map(i => i.messages.map(m => m.text).join(' '))).join(' ');
      if (/slowly/i.test(all)) return setTimeout(() => sse(res, [{ type: 'response.output_text.delta', delta: '{"items":[],"chats":[]}' }, { type: 'response.completed' }]), 6000);
      if (/break the sorter/i.test(all)) { res.writeHead(500); return res.end('{}'); }
      for (const c of data.chats) {
        for (const i of c.items) {
          const text = i.messages.map(m => m.text).join(' '), last = i.messages[i.messages.length - 1] || {};
          const label = /promo|social|recommendation/.test(i.kind || '') || /% off|offer|discount|liked your/i.test(text) ? 'noise' : /\?|today|now|arriv|waiting/i.test(text) ? 'needs' : 'later';
          const reason = label === 'noise' ? 'An offer, nothing to do' : label === 'needs' ? (/\?/.test(text) ? `${last.from || c.chat} asked you something` : 'Something happening today') : 'Nothing asked of you';
          items.push({ id: i.id, label, reason });
        }
        const said = c.items.flatMap(i => i.messages).slice(-2).map(m => (m.from ? m.from + ': ' : '') + m.text).join(' ');
        chats.push({ id: c.id, summary: `${c.items.reduce((n, i) => n + i.messages.length, 0)} new. ${said}`.slice(0, 160) });
      }
      const out = JSON.stringify({ items, chats });
      return setTimeout(() => sse(res, [{ type: 'response.output_text.delta', delta: out.slice(0, 40) }, { type: 'response.output_text.delta', delta: out.slice(40) }, { type: 'response.completed' }]), 900);
    }
    if (json.model === 'gpt-6-luna') { // Dictation clean-up (Cleanup.java): a canned tidy-up, a slow reply, or an "answer" that must be rejected.
      const raw = (prompt.match(/<transcript>\n([\s\S]*)\n<\/transcript>/) || [, ''])[1];
      if (/slowly/.test(raw)) return setTimeout(() => sse(res, [{ type: 'response.output_text.delta', delta: 'Too late.' }, { type: 'response.completed' }]), 6000);
      if (/capital of france/i.test(raw)) return sse(res, [{ type: 'response.output_text.delta', delta: 'The capital of France is Paris, which is also its largest city and home to the Eiffel Tower.' }, { type: 'response.completed' }]);
      let text = raw.replace(/\b(um|uh)\b,?\s*/gi, '').replace(/tail scale/gi, 'Tailscale').trim();
      text = text.charAt(0).toUpperCase() + text.slice(1) + (/[.!?]$/.test(text) ? '' : '.');
      return setTimeout(() => sse(res, [{ type: 'response.output_text.delta', delta: text }, { type: 'response.completed' }]), 800);
    }
    if (/came straight back/.test(prompt)) return sse(res, [{ type: 'response.output_text.delta', delta: 'The Barbican is a 10 minute walk from Moorgate.' }, { type: 'response.completed' }]);
    if (/directions/i.test(prompt)) return sse(res, [{ type: 'response.created' }, { type: 'response.output_item.done', item: { type: 'function_call', name: 'open_link',
      arguments: JSON.stringify({ url: 'https://www.google.com/maps/dir/?api=1&destination=Barbican%20Centre%2C%20London&travelmode=transit', package: 'com.google.android.apps.maps' }) } }, { type: 'response.completed' }]);
    if (/cut the line/i.test(prompt)) { // The app opens, then the connection drops before the stream ends (as when Android cuts it once Still is in the background).
      res.writeHead(200, { 'Content-Type': 'text/event-stream' });
      res.write('data: ' + JSON.stringify({ type: 'response.output_item.done', item: { type: 'function_call', name: 'open_app', arguments: JSON.stringify({ package: 'com.google.android.deskclock' }) } }) + '\n\n');
      return setTimeout(() => res.socket.resetAndDestroy(), 1500);
    }
    if (/evil/i.test(prompt)) return sse(res, [{ type: 'response.output_item.done', item: { type: 'function_call', name: 'open_link', arguments: JSON.stringify({ url: 'intent://x#Intent;end', package: null }) } }, { type: 'response.completed' }]);
    const words = 'A marathon at five minutes per kilometre takes about 3 hours 31 minutes.'.split(' ');
    sse(res, [{ type: 'response.created' }, ...words.map((w, i) => ({ type: 'response.output_text.delta', delta: (i ? ' ' : '') + w })), { type: 'response.completed' }]);
  });
}).listen(port, '127.0.0.1', () => console.log('fake responses on', port));
