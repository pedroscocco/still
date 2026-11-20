import http from 'node:http';
// Test double for the ChatGPT Responses stream, used by scripts/smoke-android.py with debug builds only.
import { writeFileSync } from 'node:fs';
const port = Number(process.env.PORT || 9150), log = process.env.FAKE_LOG || '/tmp/still-fake-last.json';
const sse = (res, events) => { res.writeHead(200, { 'Content-Type': 'text/event-stream' }); let i = 0;
  const next = () => { if (i >= events.length) return res.end(); res.write('data: ' + JSON.stringify(events[i++]) + '\n\n'); setTimeout(next, 120); }; next(); };
http.createServer((req, res) => {
  let body = ''; req.on('data', c => body += c); req.on('end', () => {
    const json = JSON.parse(body); writeFileSync(log, JSON.stringify({ headers: req.headers, body: json }, null, 2));
    const prompt = json.input[0].content[0].text;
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
