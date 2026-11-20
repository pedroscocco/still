// The assistant request log: one record per request sent from the phone, with its text. Private to this Mac
// (.local/observability/requests.json); never copy request text into Git, What's new or docs.
import { readFileSync, writeFileSync, renameSync, mkdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

const ID = /^[a-zA-Z0-9_-]{1,80}$/;
export const MODES = ['home_listen', 'composer_typed', 'composer_dictated', 'retry'];
export const OUTCOMES = ['pending', 'action', 'answer', 'error', 'cancelled', 'opened_by_name', 'signed_out'];
const KEEP_MS = 90 * 86400000, KEEP_COUNT = 5000;
const str = (v, max) => typeof v === 'string' ? v.slice(0, max) : '';
const ms = v => Math.max(0, Math.min(Number(v) || 0, 3600000));
function id(v) { if (typeof v !== 'string' || !ID.test(v)) throw Error('Invalid ID.'); return v; }
function at(v) { if (!Number.isFinite(v) || v < 0 || v > Date.now() + 86400000) throw Error('Invalid timestamp.'); return v; }

/** Only these fields survive; anything else the phone sends is dropped. */
export function normalizeRequest(r) {
  if (!r || typeof r.text !== 'string' || !r.text.trim()) throw Error('Invalid request record.');
  return {
    id: id(r.id), at: at(r.at), updatedAt: Number.isFinite(r.updatedAt) ? r.updatedAt : r.at, device: id(r.device), session: id(r.session),
    build: str(r.build, 40), mode: MODES.includes(r.mode) ? r.mode : 'unknown', text: str(r.text, 2000), transcript: str(r.transcript, 2000),
    retryOf: str(r.retryOf, 200), outcome: OUTCOMES.includes(r.outcome) ? r.outcome : 'pending', action: str(r.action, 200), target: str(r.target, 200),
    blocked: r.blocked === true, answer: str(r.answer, 2000), answerChars: Math.max(0, Math.min(Number(r.answerChars) || 0, 1e6)),
    error: str(r.error, 500), tailError: str(r.tailError, 500), ms: ms(r.ms), streamMs: ms(r.streamMs), receivedAt: Date.now(),
  };
}

export class RequestLog {
  constructor(dir) {
    this.path = join(resolve(dir), 'requests.json'); mkdirSync(resolve(dir), { recursive: true, mode: 0o700 });
    try { this.records = JSON.parse(readFileSync(this.path, 'utf8')); } catch (e) { if (e.code !== 'ENOENT') throw e; this.records = []; }
  }
  /** The phone saves a record again as a request moves on; the latest version of each id wins. */
  ingest(batch) {
    if (!Array.isArray(batch) || batch.length < 1 || batch.length > 50) throw Error('Send 1–50 request records.');
    const entries = batch.map(normalizeRequest), byId = new Map(this.records.map((r, i) => [r.id, i]));
    for (const r of entries) {
      const i = byId.get(r.id);
      if (i === undefined) { byId.set(r.id, this.records.length); this.records.push(r); }
      else if (r.updatedAt >= this.records[i].updatedAt) this.records[i] = r;
    }
    this.records = this.records.filter(r => r.at > Date.now() - KEEP_MS).sort((a, b) => a.at - b.at).slice(-KEEP_COUNT);
    const tmp = this.path + '.tmp'; writeFileSync(tmp, JSON.stringify(this.records), { mode: 0o600 }); renameSync(tmp, this.path);
    return { accepted: entries.map(r => r.id) };
  }
  list({ since = 0, device } = {}) { return this.records.filter(r => r.at >= since && (!device || r.device === device)); }
  repeats({ since = 0, window } = {}) { return repeats(this.list({ since }), { window }); }
}

// ---- Repeated tries ----

const FILLER = new Set('please pls plz can could would will you u hey hi hello ok okay um uh erm just still now the a an for me my i to'.split(' '));
/** Lower case, no accents or punctuation, without politeness and fillers ("Hey, can you open WhatsApp please?" → "open whatsapp"). */
export function normalizeText(text) {
  const plain = String(text).normalize('NFKD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
  const words = plain.split(' ').filter(w => w && !FILLER.has(w));
  return words.length ? words.join(' ') : plain;
}
function bigrams(s) { const t = s.replace(/ /g, ''), out = new Map(); for (let i = 0; i < t.length - 1; i++) { const g = t.slice(i, i + 2); out.set(g, (out.get(g) || 0) + 1); } return out; }
/** 0–1: the better of character-bigram Dice (catches misheard words) and word overlap (catches reordering). */
export function similarity(a, b) {
  a = normalizeText(a); b = normalizeText(b);
  if (!a || !b) return 0; if (a === b) return 1;
  const ga = bigrams(a), gb = bigrams(b); let shared = 0, na = 0, nb = 0;
  for (const n of ga.values()) na += n; for (const n of gb.values()) nb += n;
  for (const [g, n] of ga) shared += Math.min(n, gb.get(g) || 0);
  const dice = na + nb ? 2 * shared / (na + nb) : 0;
  const wa = new Set(a.split(' ')), wb = new Set(b.split(' ')); let both = 0; for (const w of wa) if (wb.has(w)) both++;
  return Math.max(dice, both / Math.max(wa.size, wb.size));
}
const texts = r => [r.text, r.transcript].filter(Boolean);
const bestSimilarity = (a, b) => Math.max(...texts(a).flatMap(x => texts(b).map(y => similarity(x, y))));
/**
 * Two requests are tries at the same thing when the later one is "Try something else" on the earlier, when their
 * words are nearly the same (similarity ≥ 0.75), or when they're fairly close (≥ 0.4) and the model took the same
 * action on the same target both times (asked again because the action was wrong).
 */
export function sameTry(a, b) {
  if (b.mode === 'retry' && normalizeText(a.text) === normalizeText(b.text)) return true;
  const s = bestSimilarity(a, b);
  return s >= 0.75 || (s >= 0.4 && !!a.action && a.action === b.action);
}
/**
 * Groups of two or more requests from the same phone that look like repeated tries: each one within `window`
 * (default 5 minutes) of an earlier one in the group that it matches (see sameTry). Newest groups first.
 */
export function repeats(records, { window = 5 * 60000 } = {}) {
  const sorted = [...records].sort((a, b) => a.at - b.at), parent = sorted.map((_, i) => i);
  const find = i => parent[i] === i ? i : (parent[i] = find(parent[i]));
  for (let j = 0; j < sorted.length; j++)
    for (let i = j - 1; i >= 0 && sorted[j].at - sorted[i].at <= window; i--)
      if (sorted[i].device === sorted[j].device && sameTry(sorted[i], sorted[j])) parent[find(j)] = find(i);
  const groups = new Map();
  sorted.forEach((r, i) => { const root = find(i); if (!groups.has(root)) groups.set(root, []); groups.get(root).push(r); });
  return [...groups.values()].filter(g => g.length > 1).map(g => {
    const last = g.at(-1), worked = ['action', 'answer', 'opened_by_name'].includes(last.outcome) && !last.blocked;
    return {
      device: g[0].device, from: g[0].at, to: last.at, tries: g.length,
      // "worked" only says the last try ended in an action or answer, not that it was the right one.
      ended: worked ? `${last.outcome}${last.action ? ' ' + last.action : ''}` : last.outcome,
      failedTries: g.filter(r => ['error', 'cancelled', 'pending', 'signed_out'].includes(r.outcome) || r.blocked).length,
      requests: g.map(({ receivedAt, device, session, ...r }) => r),
    };
  }).sort((a, b) => b.to - a.to);
}
