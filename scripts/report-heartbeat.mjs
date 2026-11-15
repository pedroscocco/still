#!/usr/bin/env node
// Ping the coordinator when the phone's report inbox has something new.
//
// launchd runs this every 5 minutes (scripts/install-heartbeat.sh). It only reads the
// report folders, so a quiet check does no network work. When a report is `new` and
// hasn't been announced, it POSTs the new ids once to the webhook in
// .local/reports-webhook-url (a T3 Code scheduled task bound to the coordinator thread).
// A report still `new` an hour after it was announced is sent again, in case that run
// failed. The URL holds a token: never print it or commit it.
//
//   node scripts/report-heartbeat.mjs            # check, ping if needed
//   node scripts/report-heartbeat.mjs --dry-run  # say what it would send
//
// STILL_ROOT overrides the checkout (tests); STILL_DATA_DIR matches the companion's.
import { existsSync, mkdirSync, readdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(process.env.STILL_ROOT || join(dirname(fileURLToPath(import.meta.url)), '..'));
const REPORTS = join(resolve(ROOT, process.env.STILL_DATA_DIR || '.local/observability'), 'reports');
const WEBHOOK = join(ROOT, '.local/reports-webhook-url');
const STATE = join(ROOT, '.local/state/report-heartbeat.json');
const AGAIN_AFTER = 3600_000;
const ID = /^[A-Za-z0-9_-]{8,80}$/;

const log = message => console.log(`${new Date().toISOString()} ${message}`);

function waiting() {
  if (!existsSync(REPORTS)) return [];
  const ids = [];
  for (const name of readdirSync(REPORTS).filter(n => ID.test(n)).sort()) {
    try { if (JSON.parse(readFileSync(join(REPORTS, name, 'report.json'), 'utf8')).status === 'new') ids.push(name); }
    catch { /* missing or mid-write; the next beat sees it */ }
  }
  return ids;
}

function readSent() {
  try { const sent = JSON.parse(readFileSync(STATE, 'utf8')).sent; return sent && typeof sent === 'object' ? sent : {}; }
  catch { return {}; }
}

function save(sent) {
  mkdirSync(dirname(STATE), { recursive: true, mode: 0o700 });
  writeFileSync(STATE + '.tmp', JSON.stringify({ sent }, null, 1), { mode: 0o600 });
  renameSync(STATE + '.tmp', STATE);
}

async function main() {
  const dry = process.argv.includes('--dry-run');
  const now = Date.now();
  const fresh = waiting();
  const sent = Object.fromEntries(Object.entries(readSent()).filter(([id]) => fresh.includes(id))); // forget handled reports
  const due = fresh.filter(id => !(now - (Number(sent[id]) || 0) <= AGAIN_AFTER));
  if (!dry && Object.keys(sent).length < Object.keys(readSent()).length) save(sent);
  if (!due.length) { if (dry) log(`nothing to send (${fresh.length} new, all announced)`); return 0; }
  let url = '';
  try { url = readFileSync(WEBHOOK, 'utf8').trim(); } catch {}
  if (!url) { log(`.local/reports-webhook-url is missing; cannot announce ${due.join(', ')}`); return 1; }
  const body = { event: 'still.reports.new', count: fresh.length, reports: fresh };
  if (dry) { log(`would announce ${fresh.length} new (${due.length} due): ${JSON.stringify(body)}`); return 0; }
  let status;
  try {
    const res = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json', 'User-Agent': 'still-heartbeat' }, body: JSON.stringify(body), signal: AbortSignal.timeout(20_000) });
    status = res.status;
    if (!res.ok) { log(`ping returned ${status}, will retry`); return 1; }
  } catch (e) {
    // Error messages can include the URL; report only the kind of failure.
    log(`ping failed (${e?.cause?.code || e?.name || 'error'}), will retry`); return 1;
  }
  save({ ...sent, ...Object.fromEntries(fresh.map(id => [id, now])) });
  log(`announced ${fresh.length} new report(s) (${status}): ${fresh.join(', ')}`);
  return 0;
}

process.exitCode = await main();
