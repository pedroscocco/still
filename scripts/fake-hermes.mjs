#!/usr/bin/env node
// A stand-in for hermes-agent's API server (OpenAI-compatible /v1/chat/completions with SSE), for the companion's
// tests and the emulator check. Keeps history per X-Hermes-Session-Id like Hermes does, so a reply can show it.
//   node scripts/fake-hermes.mjs [port] [key]     (defaults 8643, "fake-hermes-key")
// Messages containing "tool" emit a tool-progress event first; "approve" asks for approval; "fail" ends with an error;
// "slow" waits 12 s (keepalive comments only) before answering.
import http from 'node:http';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export function createFakeHermes({ key = 'fake-hermes-key' } = {}) {
  const sessions = new Map(), seen = [];
  const server = http.createServer(async (req, res) => {
    if (req.headers.authorization !== 'Bearer ' + key) { res.writeHead(401, { 'Content-Type': 'application/json' }); res.end('{"error":{"message":"Invalid API key"}}'); return; }
    if (req.method === 'GET' && req.url === '/v1/models') { res.writeHead(200, { 'Content-Type': 'application/json' }); res.end('{"object":"list","data":[{"id":"hermes-agent","object":"model"}]}'); return; }
    if (req.method !== 'POST' || req.url !== '/v1/chat/completions') { res.writeHead(404); res.end(); return; }
    let text = ''; for await (const c of req) text += c;
    const body = JSON.parse(text), session = req.headers['x-hermes-session-id'] || '';
    const user = body.messages.at(-1).content, history = sessions.get(session) || [];
    seen.push({ session, body });
    const frame = (data, event) => res.write((event ? 'event: ' + event + '\n' : '') + 'data: ' + JSON.stringify(data) + '\n\n');
    const chunk = (delta, finish = null, extra = {}) => frame({ id: 'chatcmpl-fake', object: 'chat.completion.chunk', choices: [{ index: 0, delta, finish_reason: finish }], ...extra });
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'X-Hermes-Session-Id': session });
    chunk({ role: 'assistant' });
    if (/slow/i.test(user)) for (let i = 0; i < 12; i++) { await new Promise(r => setTimeout(r, 1000)); res.write(': keepalive\n\n'); }
    if (/tool/i.test(user)) frame({ tool: 'terminal', emoji: '💻', label: 'ls ~/secret-dir', toolCallId: 'call_1', status: 'running' }, 'hermes.tool.progress');
    if (/approve/i.test(user)) { frame({ type: 'approval.request', command: 'rm -rf x' }, 'approval.request'); req.socket.on('close', () => res.end()); return; }
    if (/fail/i.test(user)) { chunk({}, 'error', { error: { message: 'Provider down' } }); res.end('data: [DONE]\n\n'); return; }
    const reply = history.length ? `Hermes here. You said “${user}”; earlier you said “${history.at(-1)}”.` : `Hermes here. You said “${user}”.`;
    for (const word of reply.match(/\S+\s*/g)) { chunk({ content: word }); await new Promise(r => setTimeout(r, 20)); }
    sessions.set(session, [...history, user]);
    chunk({}, 'stop'); res.end('data: [DONE]\n\n');
  });
  return { server, seen, sessions };
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const port = Number(process.argv[2] || 8643), { server } = createFakeHermes({ key: process.argv[3] || 'fake-hermes-key' });
  server.listen(port, '127.0.0.1', () => console.log(`Fake Hermes on http://127.0.0.1:${port}`));
}
