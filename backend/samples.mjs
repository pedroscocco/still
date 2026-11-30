// Voice samples for the dictation benchmark (scripts/voice-bench.mjs): Pedro records himself on the phone
// (Settings › Dictation › Record voice samples), types what he actually said, and the phone sends the raw 16 kHz
// mono WAV here with that reference. Private: stored only in .local/voice-samples/ (mode 700/600), never in Git,
// diagnostics or reports, and the companion never logs their contents.
import { mkdirSync, readFileSync, writeFileSync, renameSync, existsSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

export const RATE = 16000;
/** Two minutes, the phone's recording limit (Dictation.MAX_SECONDS), plus a little slack for the last chunk. */
export const MAX_SECONDS = 121;
export const MAX_BYTES = 44 + MAX_SECONDS * RATE * 2; // A 16-bit WAV of MAX_SECONDS: 3,872,044 bytes.
export const MAX_BODY = Math.ceil(MAX_BYTES / 3) * 4 + 200000; // Base64 audio plus the sidecar fields.
export const MAX_SAMPLES = 1000;
export const VOICES = ['normal', 'quiet', 'whisper'], PLACES = ['hand', 'desk'];
/** Where a sample made from a real dictation came from (the phone's LastTake); rehearsed samples have no origin. */
export const SURFACES = ['report', 'composer', 'home', 'pebble', 'keyboard'], TIERS = ['device', 'cloud', 'none'], AUDIO = ['raw', 'speech'];
const ID = /^[a-zA-Z0-9_-]{1,80}$/;

const str = (v, max) => typeof v === 'string' ? v.slice(0, max) : '';
function fail(message) { throw Object.assign(new Error(message), { invalid: true }); }

/** Checks a 16 kHz mono 16-bit PCM WAV and returns its duration in ms. */
export function wavDuration(bytes) {
  if (bytes.length < 44 || bytes.toString('ascii', 0, 4) !== 'RIFF' || bytes.toString('ascii', 8, 12) !== 'WAVE') fail('Send a WAV file.');
  let at = 12, format = null;
  while (at + 8 <= bytes.length) {
    const id = bytes.toString('ascii', at, at + 4), len = bytes.readUInt32LE(at + 4);
    if (id === 'fmt ') {
      if (len < 16 || at + 8 + 16 > bytes.length) fail('Broken WAV header.');
      format = { tag: bytes.readUInt16LE(at + 8), channels: bytes.readUInt16LE(at + 10), rate: bytes.readUInt32LE(at + 12), bits: bytes.readUInt16LE(at + 22) };
    } else if (id === 'data') {
      if (!format || format.tag !== 1 || format.channels !== 1 || format.rate !== RATE || format.bits !== 16) fail('Send 16 kHz mono 16-bit PCM.');
      const samples = Math.floor(Math.min(len, bytes.length - at - 8) / 2);
      if (samples < RATE / 2) fail('That recording is under half a second.');
      if (samples > MAX_SECONDS * RATE) fail('Samples can be two minutes at most.');
      return Math.round(samples * 1000 / RATE);
    }
    at += 8 + len + (len & 1);
  }
  fail('The WAV has no audio.');
}

/**
 * `origin`: a sample made from a dictation just done (hold the stop button, or the pebble), not recorded on the
 * sample page: the surface, the tier that heard it and why the cloud wasn't used, whether the audio is the raw
 * recording or only the kept speech (reports over two minutes), and when it was dictated. Absent for a rehearsed sample.
 */
function origin(v) {
  if (v == null) return undefined;
  if (typeof v !== 'object' || !SURFACES.includes(v.surface) || !TIERS.includes(v.tier) || !AUDIO.includes(v.audio)) fail('Invalid origin.');
  return { surface: v.surface, tier: v.tier, ...(typeof v.fallback === 'string' ? { fallback: str(v.fallback, 80) } : {}), audio: v.audio, ...(Number.isFinite(v.at) ? { at: v.at } : {}) };
}

/** A vocabulary list as the phone keeps it (Vocabulary.toJson): at most 100 terms with up to 8 aliases. */
function vocabulary(v) {
  if (v == null) return [];
  if (!Array.isArray(v) || v.length > 100) fail('Invalid vocabulary.');
  return v.map(e => ({ term: str(e?.term, 50), aliases: Array.isArray(e?.aliases) ? e.aliases.slice(0, 8).map(a => str(a, 50)) : [] })).filter(e => e.term);
}

export class VoiceSamples {
  constructor(dir) { this.dir = resolve(dir); }
  ensure() { mkdirSync(this.dir, { recursive: true, mode: 0o700 }); }
  write(path, bytes) { const tmp = path + '.tmp'; writeFileSync(tmp, bytes, { mode: 0o600 }); renameSync(tmp, path); }

  /**
   * Stores one sample: `{ id, at, reference, voice, place, audio (base64 WAV), device?, build?, model?, draft?,
   * fromDraft?, vocabulary?, settings?, origin? }` (origin: see `origin` above). The WAV must be 16 kHz mono 16-bit, half a second to two minutes; its
   * duration comes from the audio, not the phone. Resending an id returns `duplicate: true`.
   */
  add(input) {
    if (!input || typeof input !== 'object') fail('Send a JSON sample.');
    if (typeof input.id !== 'string' || !ID.test(input.id)) fail('Invalid sample id.');
    this.ensure();
    const sidecar = join(this.dir, input.id + '.json');
    if (existsSync(sidecar)) return { id: input.id, duplicate: true, count: this.count() };
    if (!Number.isFinite(input.at) || input.at < 0 || input.at > Date.now() + 86400000) fail('Invalid timestamp.');
    const reference = typeof input.reference === 'string' ? input.reference.trim() : '';
    if (!reference || reference.length > 4000) fail('Type what you said (under 4000 characters).');
    if (!VOICES.includes(input.voice)) fail('Tag the voice: normal, quiet or whisper.');
    if (!PLACES.includes(input.place)) fail('Tag where the phone was: hand or desk.');
    if (typeof input.audio !== 'string' || input.audio.length > Math.ceil(MAX_BYTES / 3) * 4 || !/^[A-Za-z0-9+/]*={0,2}$/.test(input.audio)) fail('Samples can be two minutes at most.');
    const wav = Buffer.from(input.audio, 'base64');
    if (wav.length > MAX_BYTES) fail('Samples can be two minutes at most.');
    const durationMs = wavDuration(wav);
    if (this.count() >= MAX_SAMPLES) fail('The Mac holds ' + MAX_SAMPLES + ' samples. Move some out of .local/voice-samples first.');
    const settings = input.settings && typeof input.settings === 'object' ? { cloud: input.settings.cloud === true, cleanup: input.settings.cleanup === true } : undefined;
    const from = origin(input.origin);
    const record = {
      id: input.id, at: input.at, receivedAt: Date.now(), reference, voice: input.voice, place: input.place, durationMs,
      device: str(input.device, 80), build: str(input.build, 40), model: str(input.model, 80),
      draft: str(input.draft, 4000), fromDraft: input.fromDraft === true, vocabulary: vocabulary(input.vocabulary), ...(settings ? { settings } : {}), ...(from ? { origin: from } : {}),
      audio: input.id + '.wav',
    };
    this.write(join(this.dir, input.id + '.wav'), wav);
    this.write(sidecar, JSON.stringify(record, null, 2));
    return { id: input.id, duplicate: false, durationMs, count: this.count() };
  }

  ids() { try { return readdirSync(this.dir).filter(n => n.endsWith('.json') && ID.test(n.slice(0, -5))).map(n => n.slice(0, -5)); } catch (e) { if (e.code === 'ENOENT') return []; throw e; } }
  count() { return this.ids().length; }
  /** Sidecars, oldest first (the bench reads the WAV beside each). */
  list() {
    return this.ids().map(id => { try { return JSON.parse(readFileSync(join(this.dir, id + '.json'), 'utf8')); } catch { return null; } })
      .filter(Boolean).sort((a, b) => a.at - b.at);
  }
}
