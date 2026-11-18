// Habit values the phone reads from the companion: GitHub commits pushed today, and numbers set by Pedro's own
// scripts. See docs/implementation.md#companion-habits.
import { createHmac } from 'node:crypto';
import { execFile } from 'node:child_process';
import { readFileSync, writeFileSync, renameSync, mkdirSync, existsSync } from 'node:fs';
import { dirname } from 'node:path';

export const KEY = /^[a-z0-9][a-z0-9_-]{0,39}$/;
export const DAY = /^\d{4}-\d{2}-\d{2}$/;
export const MAX_VALUE = 1_000_000;

/** Whether a script may set a value for {@code day} when it's {@code today}: any past day, today, or tomorrow (a zone ahead of the Mac's), never later. */
export function dayAllowed(day, today) { return Date.parse(day) <= Date.parse(today) + 86400000; }
const KEEP_DAYS = 30, MAX_KEYS = 100;

/**
 * The secret a script uses to set one key: HMAC-SHA256(pairing token, "still-habit:" + key), hex. The phone and the
 * companion both hold the pairing token, so both derive it without storing anything new; it can only set that one key.
 */
export function scriptSecret(token, key) { return createHmac('sha256', token).update('still-habit:' + key).digest('hex'); }

/** The local date ("yyyy-MM-dd") of a moment in an IANA time zone. Throws RangeError for an unknown zone. */
export function localDay(at, timeZone) {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(new Date(at));
  const get = type => parts.find(p => p.type === type).value;
  return `${get('year')}-${get('month')}-${get('day')}`;
}
export function validZone(tz) { try { localDay(0, tz); return true; } catch { return false; } }
export const macZone = () => Intl.DateTimeFormat().resolvedOptions().timeZone;

/** An object with no prototype: a key such as "constructor" or "toString" is just a key, never Object's own. */
const bare = () => Object.create(null);

/** Values scripts set: { key: { day: value } }, kept for 30 days in one private JSON file. Every level has no prototype. */
export class HabitValues {
  constructor(file) {
    this.file = file; this.data = bare();
    let stored = null;
    try { if (file && existsSync(file)) stored = JSON.parse(readFileSync(file, 'utf8')); } catch {}
    if (stored && typeof stored === 'object' && !Array.isArray(stored))
      for (const [k, days] of Object.entries(stored)) {
        if (!KEY.test(k) || !days || typeof days !== 'object' || Array.isArray(days)) continue;
        const kept = this.data[k] = bare();
        for (const [d, v] of Object.entries(days)) if (DAY.test(d) && Number.isFinite(v)) kept[d] = v;
      }
  }
  set(key, day, value) {
    if (!this.data[key] && Object.keys(this.data).length >= MAX_KEYS) throw new Error('Too many keys.');
    const days = this.data[key] ||= bare(); days[day] = value;
    const oldest = new Date(Date.now() - KEEP_DAYS * 86400000).toISOString().slice(0, 10);
    for (const d of Object.keys(days)) if (d < oldest) delete days[d];
    if (this.file) {
      mkdirSync(dirname(this.file), { recursive: true });
      const part = this.file + '.part'; writeFileSync(part, JSON.stringify(this.data), { mode: 0o600 }); renameSync(part, this.file);
    }
  }
  get(keys, days) {
    const out = bare();
    for (const k of keys) { const stored = this.data[k]; if (!stored) continue; out[k] = bare(); for (const d of days) if (d in stored) out[k][d] = stored[d]; }
    return out;
  }
}

export class GitHubError extends Error {}
const SIGN_IN = 'Run “gh auth login” on the Mac.';

/** The GitHub token: `.local/github-token` if present, else `gh auth token`. Never logged. */
export function defaultGitHubToken(file = '.local/github-token') {
  return async () => {
    try { const t = readFileSync(file, 'utf8').trim(); if (t) return t; } catch {}
    return new Promise(resolve => execFile('gh', ['auth', 'token'], { timeout: 5000 }, (err, out) => resolve(err ? '' : String(out).trim())));
  };
}

/**
 * Counts commits the authenticated GitHub user pushed on given local days. Reads the user's own events (public and
 * private) and, for each push, the commits it added (`compare` before...head, or the default branch for a new
 * branch). Every commit a push adds counts, whoever authored it: Pedro's commits are often authored under another
 * linked account, so filtering by author would miss them (a merge of someone else's work counts too). Each commit
 * counts once, on the day it was first pushed.
 */
export function createGitHub({ fetch = globalThis.fetch, token = defaultGitHubToken(), ttl = 60000 } = {}) {
  let login = null; const compared = new Map(), branches = new Map(), recent = new Map();
  async function api(path) {
    const secret = await token(); if (!secret) throw new GitHubError(SIGN_IN);
    let res;
    try {
      res = await fetch('https://api.github.com' + path, { headers: { Authorization: 'Bearer ' + secret, Accept: 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28', 'User-Agent': 'still-companion' }, signal: AbortSignal.timeout(10000) });
    } catch { throw new GitHubError('GitHub can’t be reached from the Mac.'); }
    if (res.status === 401) { login = null; throw new GitHubError(SIGN_IN); }
    if (res.status === 403 || res.status === 429) throw new GitHubError('GitHub is rate limiting the Mac. Try again later.');
    if (!res.ok) { const e = new GitHubError('GitHub answered ' + res.status + '.'); e.status = res.status; throw e; }
    return res.json();
  }
  async function pushed(event) {
    const repo = event.repo?.name, p = event.payload || {};
    if (Array.isArray(p.commits) && p.commits.length) // Older payloads list the push's commits (pushed by the user).
      return p.commits.filter(c => c.distinct !== false && typeof c.sha === 'string').map(c => c.sha);
    if (typeof repo !== 'string' || typeof p.head !== 'string') return [];
    let base = p.before;
    if (!base || /^0+$/.test(base)) { // A new branch: what it adds over the default branch.
      if (!branches.has(repo)) branches.set(repo, (await api(`/repos/${repo}`)).default_branch);
      base = branches.get(repo);
    }
    const id = `${repo}:${base}...${p.head}`;
    if (!compared.has(id)) {
      let shas = [];
      try {
        const diff = await api(`/repos/${repo}/compare/${encodeURIComponent(base)}...${p.head}`);
        shas = (diff.commits || []).filter(c => typeof c.sha === 'string').map(c => c.sha);
      } catch (e) { if (!e.status) throw e; } // A gone branch or rewritten history: skip that push.
      if (compared.size > 2000) compared.clear(); compared.set(id, shas);
    }
    return compared.get(id);
  }
  async function count(days, tz) {
    login ||= (await api('/user')).login;
    const wanted = new Set(days), oldest = [...days].sort()[0], events = [];
    for (let page = 1; page <= 3; page++) {
      const batch = await api(`/users/${encodeURIComponent(login)}/events?per_page=100&page=${page}`);
      events.push(...batch);
      // The list is newest first, roughly (pushes can be a little out of order): stop once a page is all older.
      if (batch.length < 100 || batch.every(e => localDay(e.created_at, tz) < oldest)) break;
    }
    const counts = Object.fromEntries(days.map(d => [d, 0])), seen = new Set();
    events.sort((a, b) => Date.parse(a.created_at) - Date.parse(b.created_at)); // Oldest first: a commit counts on its first push.
    for (const e of events) {
      if (e.type !== 'PushEvent') continue;
      const day = localDay(e.created_at, tz); if (!wanted.has(day)) continue;
      for (const sha of await pushed(e)) if (!seen.has(sha)) { seen.add(sha); counts[day]++; }
    }
    return counts;
  }
  /** { day: count } for these days in zone tz; cached for `ttl` so phone refreshes don't hammer GitHub. */
  return {
    commits(days, tz) {
      const id = tz + '|' + days.join(','), hit = recent.get(id);
      if (hit && Date.now() - hit.at < ttl) return hit.result;
      const result = count(days, tz); recent.set(id, { at: Date.now(), result });
      result.catch(() => recent.delete(id));
      if (recent.size > 20) recent.delete(recent.keys().next().value);
      return result;
    },
  };
}
