#!/usr/bin/env node
// The dictation benchmark: scores Still's transcription variants against Pedro's own voice samples (recorded with
// Settings › Dictation › Record voice samples, stored by the companion in .local/voice-samples/). Run it from the
// deployed checkout (~/code/still). See docs/implementation.md#voice-samples-and-the-benchmark.
//
//   node scripts/voice-bench.mjs setup [--models-from DIR]   venv (sherpa-onnx, numpy, onnxruntime) and the pinned models
//   node scripts/voice-bench.mjs [run] [options]              score the samples
//   node scripts/voice-bench.mjs synth DIR                    make synthetic samples with macOS `say` (whisper levels)
//
// Run options:
//   --samples DIR       default .local/voice-samples
//   --only a_gate,b     on-device variants to run (a_gate, a_cutter, b; default all three)
//   --cloud             also (c) ChatGPT's transcribe endpoint with the Codex sign-in on this Mac (~/.codex/auth.json).
//                       UPLOADS the speech of every sample to OpenAI, where it is kept for 30 days. Off unless asked.
//   --cleanup           also (e) the clean-up pass (gpt-6-luna, text only) on b and c. Sends transcripts to OpenAI.
//   --vocabulary FILE   a vocabulary JSON ([{term, aliases}]) instead of each sample's own (what the phone had)
//   --limit N, --detail (print every transcript), --json FILE (default .local/voice-bench/results/<time>.json)
//
// Variants: a_gate and a_cutter are the old level gate (whole clip, and home/report's phrase cutter); b is today's
// Silero + gain + whole clip; c the cloud tier with the phone's guard and fallback to b; "+vocab" adds the vocabulary
// pass (d); "+cleanup" the clean-up pass after it (e). Tokens are never printed, and results (which hold Pedro's words)
// stay in .local/.
import { spawn, execFileSync } from 'node:child_process';
import { createHash, randomUUID } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync, copyFileSync, rmSync, mkdtempSync, renameSync, createWriteStream } from 'node:fs';
import { tmpdir, homedir } from 'node:os';
import { join, resolve, dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { apply as vocabularyPass, promptLines } from './bench/vocabulary.mjs';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const LOCAL = join(ROOT, '.local/voice-bench'), VENV = join(LOCAL, 'venv'), MODELS = join(LOCAL, 'models');
const PYTHON = join(VENV, 'bin/python');
const PACKAGES = ['sherpa-onnx==2.0.2', 'numpy==2.5.5', 'onnxruntime==1.32.0'];
// The phone's pinned files: Dictation.FILES (same revision and hashes) and android/app/build.gradle's Silero.
const PARAKEET = 'https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/ed5d745623472f97cfc2e6c2916ee248798fc5a8/';
const FILES = [
  ['tokens.txt', 'd58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d', PARAKEET + 'tokens.txt'],
  ['decoder.int8.onnx', '0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5', PARAKEET + 'decoder.int8.onnx'],
  ['joiner.int8.onnx', 'cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98', PARAKEET + 'joiner.int8.onnx'],
  ['encoder.int8.onnx', '1afbe69c1ffdabee94755f42e4daf1d93549131a3da11356bda84fcef0f2c479', PARAKEET + 'encoder.int8.onnx'],
  ['silero_vad.onnx', '9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6', 'https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx'],
];
const ON_DEVICE = ['a_gate', 'a_cutter', 'b'];
const LABELS = { a_gate: 'old gate, whole clip', a_cutter: 'old gate, phrase cutter', b: 'Silero + gain + whole clip', c: 'cloud (fallback b)' };

// ---- Scoring ----

/** Lowercase words without punctuation (apostrophes inside words kept, ’ as '). */
export const words = s => String(s || '').toLowerCase().replace(/[’‘]/g, "'").replace(/[^\p{L}\p{N}']+/gu, ' ').split(' ').map(w => w.replace(/^'+|'+$/g, '')).filter(Boolean);

/** Word error rate against the reference: {errors, words, wer}. An empty reference counts every hypothesis word. */
export function wer(reference, hypothesis) {
  const r = words(reference), h = words(hypothesis);
  let prev = Array.from({ length: h.length + 1 }, (_, i) => i);
  for (let i = 1; i <= r.length; i++) {
    const cur = [i];
    for (let j = 1; j <= h.length; j++) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (r[i - 1] === h[j - 1] ? 0 : 1));
    prev = cur;
  }
  const errors = prev[h.length];
  return { errors, words: r.length, wer: r.length ? errors / r.length : (errors ? 1 : 0) };
}

const escape = s => s.replace(/[\\^$.*+?()[\]{}|/]/g, '\\$&');
const count = (text, term) => (String(text).match(new RegExp(`(?<![\\p{L}\\p{N}])${escape(term)}(?![\\p{L}\\p{N}])`, 'gu')) || []).length;
/** Vocabulary terms in the reference (ignoring case) and how many the transcript spells exactly as the term. */
export function vocabularyHits(vocabulary, reference, hypothesis) {
  let hits = 0, total = 0;
  for (const { term } of vocabulary || []) {
    const want = (String(reference).match(new RegExp(`(?<![\\p{L}\\p{N}])${escape(term)}(?![\\p{L}\\p{N}])`, 'giu')) || []).length;
    total += want; hits += Math.min(want, count(hypothesis, term));
  }
  return { hits, total };
}

// ---- The phone's clean-up and cloud rules, read from or mirrored on Still's Java ----

const javaSource = name => readFileSync(join(ROOT, 'android/app/src/main/java/dev/still/launcher', name), 'utf8');
const literals = code => [...code.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map(m => JSON.parse('"' + m[1] + '"')).join('');
/** Cleanup.instructions(vocabulary), read from Cleanup.java so the bench always sends the phone's own prompt. */
export function cleanupInstructions(vocabulary) {
  const src = javaSource('Cleanup.java'), start = src.indexOf('static String instructions('), end = src.indexOf('\n    }\n', start);
  const body = src.slice(src.indexOf('return ', start), end), split = body.indexOf('(words.isEmpty() ? "" :');
  if (start < 0 || split < 0) throw Error('Couldn’t read the clean-up prompt from Cleanup.java; update cleanupInstructions in voice-bench.mjs.');
  const lines = promptLines(vocabulary || []);
  return literals(body.slice(0, split)) + (lines ? literals(body.slice(split + '(words.isEmpty() ? "" :'.length)) + lines : '');
}
const cleanupModel = () => javaSource('Cleanup.java').match(/MODEL = "([^"]+)"/)[1];
/** Cleanup.accept */
function accept(raw, output) {
  let text = output.replace(/<\/?(transcript|field_before|field_after)>/g, '').trim();
  if (text.length > 1 && text.startsWith('"') && text.endsWith('"') && !raw.startsWith('"')) text = text.slice(1, -1).trim();
  return !text || text.length > raw.length * 1.4 + 20 ? null : text;
}
/** Cleanup.budget */
const cleanupBudget = chars => Math.min(25000, 3000 + Math.max(0, chars - 200) * 4);
/** Transcribe.budget, from the start of the upload */
const cloudBudget = seconds => 2000 + Math.round(Math.max(0, seconds) * 30);
const SIGN_OFFS = new Set(['you', 'thank you', 'thanks', 'thank you very much', 'thank you so much', 'thanks for watching', 'thank you for watching', 'thanks for listening', 'thank you for listening', 'bye', 'bye bye', 'goodbye', 'see you', 'see you next time', 'subscribe', 'please subscribe', 'like and subscribe', 'cheers', 'okay', 'ok', 'hmm', 'mm', 'um', 'uh', 'oh']);
const plain = s => String(s || '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
/** Transcribe.guard: why a cloud reply is dropped for the on-device text, or null. */
export function guard(text, voiceSeconds, accountName) {
  const said = plain(text); if (!said) return 'empty';
  const name = plain(accountName);
  if (name && (said === name || said === name.split(' ')[0])) return 'account_name';
  if (voiceSeconds < 3 && SIGN_OFFS.has(said)) return 'sign_off';
  if (text.trim().length > 25 * Math.max(0, voiceSeconds) + 20) return 'too_long';
  return null;
}

// ---- ChatGPT with the Codex sign-in on this Mac (tokens never printed) ----

function codexAuth() {
  let auth; try { auth = JSON.parse(readFileSync(join(homedir(), '.codex/auth.json'), 'utf8')); } catch { throw Error('No Codex sign-in on this Mac (~/.codex/auth.json). Run `codex login` first.'); }
  const t = auth.tokens || {}; if (!t.access_token) throw Error('The Codex sign-in has no access token. Run `codex login`.');
  let name = ''; try { name = JSON.parse(Buffer.from(String(t.id_token).split('.')[1], 'base64url').toString()).name || ''; } catch {}
  return { token: t.access_token, account: t.account_id || '', name };
}
const signInHint = status => status === 401 || status === 403 ? ' (sign-in expired: run `codex` once to refresh it)' : '';

async function cloudTranscribe(auth, file, mime, name) {
  const form = new FormData(); form.append('file', new Blob([readFileSync(file)], { type: mime }), name);
  const started = Date.now();
  const res = await fetch('https://chatgpt.com/backend-api/transcribe', { method: 'POST', body: form,
    headers: { Authorization: 'Bearer ' + auth.token, 'ChatGPT-Account-Id': auth.account, 'User-Agent': 'codex-cli', originator: 'codex_cli_rs', Accept: 'application/json' } });
  const ms = Date.now() - started;
  if (!res.ok) return { error: 'HTTP ' + res.status + signInHint(res.status), ms };
  try { return { text: String((await res.json()).text ?? ''), ms }; } catch { return { error: 'bad reply', ms }; }
}

async function cleanUp(auth, raw, vocabulary) {
  const body = { model: cleanupModel(), instructions: cleanupInstructions(vocabulary),
    input: [{ type: 'message', role: 'user', content: [{ type: 'input_text', text: '<transcript>\n' + raw + '\n</transcript>' }] }],
    reasoning: { effort: 'low' }, store: false, stream: true, prompt_cache_key: 'still-cleanup-bench' };
  const started = Date.now();
  const res = await fetch('https://chatgpt.com/backend-api/codex/responses', { method: 'POST', body: JSON.stringify(body),
    headers: { Authorization: 'Bearer ' + auth.token, 'chatgpt-account-id': auth.account, 'OpenAI-Beta': 'responses=experimental', originator: 'codex_cli_rs',
      session_id: randomUUID(), Accept: 'text/event-stream', 'Content-Type': 'application/json' } });
  if (!res.ok) return { error: 'HTTP ' + res.status + signInHint(res.status), ms: Date.now() - started };
  let out = '';
  for (const line of (await res.text()).split('\n')) if (line.startsWith('data:')) { try { const e = JSON.parse(line.slice(5)); if (e.type === 'response.output_text.delta') out += e.delta; } catch {} }
  return { text: out, ms: Date.now() - started };
}

// ---- Setup ----

const sha256 = file => createHash('sha256').update(readFileSync(file)).digest('hex');
async function setup(args) {
  mkdirSync(MODELS, { recursive: true, mode: 0o700 });
  if (!existsSync(PYTHON)) { console.log('Creating ' + VENV); execFileSync('python3', ['-m', 'venv', VENV], { stdio: 'inherit' }); }
  execFileSync(PYTHON, ['-m', 'pip', 'install', '-q', ...PACKAGES], { stdio: 'inherit' });
  for (const [name, hash, url] of FILES) {
    const target = join(MODELS, name);
    if (existsSync(target) && sha256(target) === hash) { console.log('ok  ' + name); continue; }
    const from = args['models-from'] && join(args['models-from'], name);
    if (from && existsSync(from) && sha256(from) === hash) { copyFileSync(from, target); console.log('copied ' + name); continue; }
    console.log('downloading ' + name + ' …');
    const res = await fetch(url); if (!res.ok) throw Error(name + ': HTTP ' + res.status);
    const part = target + '.part', out = createWriteStream(part);
    for await (const chunk of res.body) out.write(chunk);
    await new Promise(r => out.end(r));
    if (sha256(part) !== hash) { rmSync(part); throw Error(name + ' failed verification'); }
    renameSync(part, target); console.log('ok  ' + name);
  }
  execFileSync(PYTHON, [join(ROOT, 'scripts/voice-bench.py'), '--self-test', join(ROOT, 'scripts/fixtures/voice-bench-cases.json')], { stdio: 'inherit' });
}

// ---- Synthetic samples (macOS `say`), to try the bench without real recordings ----

function readWav(file) {
  const b = readFileSync(file); let at = 12;
  while (at + 8 <= b.length) { const id = b.toString('ascii', at, at + 4), len = b.readUInt32LE(at + 4); if (id === 'data') { const n = Math.floor(Math.min(len, b.length - at - 8) / 2), x = new Float64Array(n); for (let i = 0; i < n; i++) x[i] = b.readInt16LE(at + 8 + 2 * i) / 32768; return x; } at += 8 + len + (len & 1); }
  throw Error(file + ': no audio');
}
function writeWav(file, x) {
  const h = Buffer.alloc(44), d = Buffer.alloc(x.length * 2);
  for (let i = 0; i < x.length; i++) d.writeInt16LE(Math.max(-32768, Math.min(32767, Math.round(x[i] * 32768))), i * 2);
  h.write('RIFF', 0); h.writeUInt32LE(36 + d.length, 4); h.write('WAVEfmt ', 8); h.writeUInt32LE(16, 16); h.writeUInt16LE(1, 20); h.writeUInt16LE(1, 22);
  h.writeUInt32LE(16000, 24); h.writeUInt32LE(32000, 28); h.writeUInt16LE(2, 32); h.writeUInt16LE(16, 34); h.write('data', 36); h.writeUInt32LE(d.length, 40);
  writeFileSync(file, Buffer.concat([h, d]), { mode: 0o600 });
}
function synth(dir) {
  if (!dir) throw Error('Use: node scripts/voice-bench.mjs synth DIR');
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  const vocabulary = [{ term: 'Marta', aliases: [] }, { term: 'Porto', aliases: [] }, { term: 'Tailscale', aliases: ['tail scale'] }];
  const sentences = ['Text Marta that I will be a little late tonight.', 'Remind me to water the plants before I leave for Porto.',
    'Can you move my dentist appointment to Thursday afternoon?', 'Is Tailscale still connected on the Mac?'];
  // [voice tag, macOS voice, attenuation dB]: normal speech; quieter speech; the Whisper voice at Pedro's level (-8 dB) and far below the old gate (-20 dB).
  const takes = [['normal', 'Samantha', 0], ['quiet', 'Samantha', -18], ['whisper', 'Whisper', -8], ['whisper', 'Whisper', -20]];
  let seed = 7; const rand = () => (seed = (seed * 1103515245 + 12345) % 2147483648) / 2147483648;
  let n = 0;
  for (const [i, text] of sentences.entries()) for (const [voice, sayVoice, db] of takes.filter((_, k) => (k + i) % 2 === 0 || k === 2)) {
    const id = `synth-${++n}-${voice}${db}`, raw = join(dir, id + '.say.wav');
    execFileSync('say', ['-v', sayVoice, '-o', raw, '--data-format=LEI16@16000', text]);
    const speech = readWav(raw); rmSync(raw);
    const lead = 9600, x = new Float64Array(lead + speech.length + 9600), g = 10 ** (db / 20);
    let b0 = 0, b1 = 0, b2 = 0; // A quiet pink-ish noise floor around -66 dBFS RMS (a quiet room).
    for (let k = 0; k < x.length; k++) { const w = rand() * 2 - 1; b0 = 0.99765 * b0 + w * 0.099; b1 = 0.963 * b1 + w * 0.2965; b2 = 0.57 * b2 + w * 1.0527; x[k] = (b0 + b1 + b2 + w * 0.1848) * 0.00025; }
    for (let k = 0; k < speech.length; k++) x[lead + k] += speech[k] * g;
    writeWav(join(dir, id + '.wav'), x);
    writeFileSync(join(dir, id + '.json'), JSON.stringify({ id, at: Date.now(), reference: text, voice, place: 'desk', durationMs: Math.round(x.length / 16), device: 'synthetic',
      build: 'synthetic (say -v ' + sayVoice + ', ' + db + ' dB)', model: 'macOS say', draft: '', fromDraft: false, vocabulary, audio: id + '.wav' }, null, 2), { mode: 0o600 });
    console.log(id.padEnd(24), text);
  }
  console.log(`\n${n} synthetic samples in ${dir}. Score them with: node scripts/voice-bench.mjs --samples ${dir}`);
}

// ---- Running ----

function runPython(samples, variants, clipDir) {
  return new Promise((resolveRun, reject) => {
    const p = spawn(PYTHON, [join(ROOT, 'scripts/voice-bench.py'), '--models', MODELS, '--variants', variants.join(','), ...(clipDir ? ['--clip-dir', clipDir] : [])], { stdio: ['pipe', 'pipe', 'inherit'] });
    const out = []; let buffer = '';
    p.stdout.on('data', d => { buffer += d; let i; while ((i = buffer.indexOf('\n')) >= 0) { const line = buffer.slice(0, i); buffer = buffer.slice(i + 1); if (line.trim()) { const r = JSON.parse(line); out.push(r); process.stderr.write(`  ${r.id.slice(0, 18).padEnd(18)} ${r.variant.padEnd(8)} ${String(r.ms).padStart(6)} ms\n`); } } });
    p.on('error', reject); p.on('close', code => code === 0 ? resolveRun(out) : reject(Error('voice-bench.py exited with ' + code)));
    for (const s of samples) p.stdin.write(JSON.stringify({ id: s.id, wav: s.wav }) + '\n');
    p.stdin.end();
  });
}

function loadSamples(dir) {
  if (!existsSync(dir)) throw Error(`No samples in ${dir}. Record some on the phone (Settings › Dictation › Record voice samples), or make synthetic ones with: node scripts/voice-bench.mjs synth DIR`);
  return readdirSync(dir).filter(n => n.endsWith('.json')).map(n => { try { return JSON.parse(readFileSync(join(dir, n), 'utf8')); } catch { return null; } })
    .filter(s => s && s.id && s.reference && existsSync(join(dir, s.audio || s.id + '.wav'))).map(s => ({ ...s, wav: join(dir, s.audio || s.id + '.wav') }))
    .sort((a, b) => a.at - b.at || a.id.localeCompare(b.id));
}

const pct = v => v == null || Number.isNaN(v) ? '—' : (v * 100).toFixed(0) + '%';
const median = list => { const s = list.filter(Number.isFinite).sort((a, b) => a - b); return s.length ? s[Math.floor((s.length - 1) / 2)] : null; };
function table(rows) {
  const widths = rows[0].map((_, i) => Math.max(...rows.map(r => String(r[i]).length)));
  return rows.map((r, k) => r.map((c, i) => i ? String(c).padStart(widths[i]) : String(c).padEnd(widths[i])).join('  ') + (k === 0 ? '\n' + widths.map(w => '─'.repeat(w)).join('  ') : '')).join('\n');
}

async function run(args) {
  if (!existsSync(PYTHON) || !FILES.every(([n]) => existsSync(join(MODELS, n)))) throw Error('Run `node scripts/voice-bench.mjs setup` first (a venv and ~670 MB of models in .local/voice-bench).');
  const dir = resolve(args.samples || join(ROOT, '.local/voice-samples'));
  let samples = loadSamples(dir); if (args.limit) samples = samples.slice(0, Number(args.limit));
  if (!samples.length) throw Error('No samples with a reference and audio in ' + dir + '.');
  const override = args.vocabulary ? JSON.parse(readFileSync(args.vocabulary, 'utf8')) : null;
  const onDevice = (args.only ? String(args.only).split(',') : ON_DEVICE).filter(v => ON_DEVICE.includes(v));
  if ((args.cloud || args.cleanup) && !onDevice.includes('b')) onDevice.push('b'); // The cloud tier uploads b's kept speech and falls back to b.
  const auth = args.cloud || args.cleanup ? codexAuth() : null;
  if (args.cloud) console.error('Cloud transcription is on: each sample’s speech goes to OpenAI (kept 30 days as a ChatGPT file).');
  if (args.cleanup) console.error('Clean-up is on: transcripts go to ' + cleanupModel() + '.');
  console.error(`${samples.length} samples from ${dir}; on-device variants: ${onDevice.join(', ')}`);

  const clipDir = args.cloud ? mkdtempSync(join(tmpdir(), 'still-bench-')) : null;
  const results = new Map(samples.map(s => [s.id, { sample: s, variants: {} }]));
  try {
    for (const r of await runPython(samples, onDevice, clipDir)) results.get(r.id).variants[r.variant] = r;
    if (args.cloud) for (const s of samples) {
      const b = results.get(s.id).variants.b, base = { text: b.text, fallback: null, ms: null };
      if (b.speechSeconds < 0.3) { results.get(s.id).variants.c = { ...base, fallback: 'skipped: no speech' }; continue; } // As the phone: never upload without speech.
      let file = join(clipDir, s.id + '.wav'), mime = 'audio/wav', name = 'audio.wav';
      try { execFileSync('afconvert', ['-f', 'm4af', '-d', 'aac', '-b', '32000', '-c', '1', file, file + '.m4a'], { stdio: 'ignore' }); file += '.m4a'; mime = 'audio/mp4'; name = 'audio.m4a'; } catch {} // AAC 32 kbps mono, as the phone; WAV if it fails.
      const reply = await cloudTranscribe(auth, file, mime, name), budget = cloudBudget(b.keptSeconds);
      const why = reply.error ? 'error: ' + reply.error : reply.ms > budget ? 'slow: ' + reply.ms + ' ms > ' + budget : guard(reply.text, b.speechSeconds, auth.name);
      results.get(s.id).variants.c = { text: why ? b.text : reply.text.trim(), cloud: reply.text ?? null, fallback: why, ms: reply.ms, format: name.split('.')[1] };
      process.stderr.write(`  ${s.id.slice(0, 18).padEnd(18)} c        ${String(reply.ms).padStart(6)} ms${why ? '  fallback: ' + why : ''}\n`);
    }
  } finally { if (clipDir) rmSync(clipDir, { recursive: true, force: true }); }

  // (d) the vocabulary pass on each, and (e) clean-up after it, as on the phone.
  for (const { sample, variants } of results.values()) {
    const vocabulary = override || sample.vocabulary || [];
    for (const v of Object.keys(variants)) variants[v + '+vocab'] = { text: vocabularyPass(vocabulary, variants[v].text || ''), ms: variants[v].ms };
    if (args.cleanup) for (const v of ['b', 'c'].filter(v => variants[v])) {
      const raw = variants[v + '+vocab'].text;
      if (!raw.trim()) { variants[v + '+vocab+cleanup'] = { text: raw, ms: 0, cleanup: 'skipped' }; continue; }
      const r = await cleanUp(auth, raw, vocabulary), budget = cleanupBudget(raw.length);
      let text = r.error ? null : accept(raw, r.text), outcome = r.error ? 'error: ' + r.error : text == null ? 'rejected' : r.ms > budget ? 'timeout' : 'cleaned';
      if (outcome !== 'cleaned') text = raw; else text = vocabularyPass(vocabulary, text);
      variants[v + '+vocab+cleanup'] = { text, ms: r.ms, cleanup: outcome, model: r.text ?? null };
      process.stderr.write(`  ${sample.id.slice(0, 18).padEnd(18)} ${(v + '+e').padEnd(8)} ${String(r.ms).padStart(6)} ms  ${outcome}\n`);
    }
  }

  // Scores
  const names = [...new Set([...results.values()].flatMap(r => Object.keys(r.variants)))].sort((a, b) => a.length - b.length || a.localeCompare(b))
    .sort((a, b) => ['a_gate', 'a_cutter', 'b', 'c'].indexOf(a.split('+')[0]) - ['a_gate', 'a_cutter', 'b', 'c'].indexOf(b.split('+')[0]));
  for (const { sample, variants } of results.values()) for (const v of Object.values(variants)) {
    Object.assign(v, wer(sample.reference, v.text), { vocabulary: vocabularyHits(override || sample.vocabulary, sample.reference, v.text) });
  }
  const groups = { all: () => true, normal: s => s.voice === 'normal', quiet: s => s.voice === 'quiet', whisper: s => s.voice === 'whisper', hand: s => s.place === 'hand', desk: s => s.place === 'desk' };
  const summary = {};
  for (const name of names) {
    const row = summary[name] = { label: (LABELS[name.split('+')[0]] || name) + name.slice(name.split('+')[0].length) };
    for (const [g, test] of Object.entries(groups)) {
      const list = [...results.values()].filter(r => test(r.sample) && r.variants[name]).map(r => r.variants[name]);
      const words = list.reduce((a, v) => a + v.words, 0), errors = list.reduce((a, v) => a + v.errors, 0);
      row[g] = list.length ? { samples: list.length, wer: words ? errors / words : null, meanWer: list.reduce((a, v) => a + v.wer, 0) / list.length } : null;
    }
    const all = [...results.values()].map(r => r.variants[name]).filter(Boolean);
    const hits = all.reduce((a, v) => a + v.vocabulary.hits, 0), total = all.reduce((a, v) => a + v.vocabulary.total, 0);
    row.vocabulary = { hits, total, rate: total ? hits / total : null };
    row.medianMs = median(all.map(v => v.ms)); row.fallbacks = all.filter(v => v.fallback).length;
  }

  const used = Object.keys(groups).filter(g => g !== 'all' && names.some(n => summary[n][g]));
  console.log(`\nWord error rate (all words of all samples pooled; lower is better), ${samples.length} samples:\n`);
  console.log(table([['variant', 'all', ...used, 'vocab terms', 'median ms'],
    ...names.map(n => [n.padEnd(8) + '  ' + summary[n].label, pct(summary[n].all?.wer), ...used.map(g => summary[n][g] ? pct(summary[n][g].wer) + ' (' + summary[n][g].samples + ')' : '—'),
      summary[n].vocabulary.total ? `${summary[n].vocabulary.hits}/${summary[n].vocabulary.total}` : '—', summary[n].medianMs ?? '—'])]));
  console.log('\nms: on this Mac for a/b (the phone is slower), the request for c and +cleanup. Per sample:\n');
  const shown = names.filter(n => !n.endsWith('+vocab') || args.detail);
  console.log(table([['sample', 'tags', 's', ...shown],
    ...[...results.values()].map(({ sample, variants }) => [sample.id.slice(0, 18), sample.voice + '/' + sample.place, (sample.durationMs / 1000).toFixed(1), ...shown.map(n => variants[n] ? pct(variants[n].wer) : '—')])]));
  if (args.detail) for (const { sample, variants } of results.values()) {
    console.log(`\n${sample.id}  ${sample.voice}/${sample.place}\n  reference         ${JSON.stringify(sample.reference)}`);
    for (const n of names) if (variants[n]) console.log(`  ${n.padEnd(17)} ${pct(variants[n].wer).padStart(4)}  ${JSON.stringify(variants[n].text)}${variants[n].fallback ? '  [' + variants[n].fallback + ']' : ''}`);
  }
  const out = args.json || join(LOCAL, 'results', new Date().toISOString().replace(/[:.]/g, '-') + '.json');
  mkdirSync(dirname(out), { recursive: true, mode: 0o700 });
  writeFileSync(out, JSON.stringify({ at: Date.now(), samplesDir: dir, options: { cloud: !!args.cloud, cleanup: !!args.cleanup, vocabulary: args.vocabulary || 'per sample' }, summary,
    samples: [...results.values()].map(({ sample, variants }) => ({ id: sample.id, voice: sample.voice, place: sample.place, durationMs: sample.durationMs, reference: sample.reference, draft: sample.draft, variants })) }, null, 2), { mode: 0o600 });
  console.log(`\nFull results (with transcripts; private): ${out}`);
}

function parse(argv) {
  const args = { _: [] };
  for (let i = 0; i < argv.length; i++) { const a = argv[i]; if (!a.startsWith('--')) { args._.push(a); continue; } const k = a.slice(2); if (['cloud', 'cleanup', 'detail'].includes(k)) args[k] = true; else args[k] = argv[++i]; }
  return args;
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
  const args = parse(process.argv.slice(2)), command = args._[0] || 'run';
  try {
    if (command === 'setup') await setup(args);
    else if (command === 'synth') synth(args._[1]);
    else if (command === 'run') await run(args);
    else throw Error('Use: setup [--models-from DIR] | run [--samples DIR] [--only a_gate,a_cutter,b] [--cloud] [--cleanup] [--vocabulary FILE] [--detail] | synth DIR');
  } catch (e) { console.error(e.message); process.exit(1); }
}
