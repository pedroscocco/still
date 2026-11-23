#!/usr/bin/env node
// Experiment "Hermes from home": gives the companion a key for Hermes's API server. Run in the deployed checkout.
//   node scripts/setup-hermes.mjs                       create .local/hermes.json with a new random key (kept if it exists)
//   node scripts/setup-hermes.mjs --hermes-env <file>   also append API_SERVER_* (with that key) to Hermes's .env
//   node scripts/setup-hermes.mjs --key-stdin           store a key you already have (read from stdin) instead
//   node scripts/setup-hermes.mjs --check               ask Hermes's API server whether it accepts the key
// The key is never printed. --hermes-env refuses a file that already sets API_SERVER_KEY or API_SERVER_ENABLED.
import { readFileSync, writeFileSync, appendFileSync, existsSync, mkdirSync, chmodSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
import { checkConfig, loadConfig } from '../backend/experiments/hermes.mjs';

const file = process.env.STILL_HERMES_FILE || '.local/hermes.json', args = process.argv.slice(2);
const option = name => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : undefined; };
mkdirSync('.local', { recursive: true, mode: 0o700 });
const save = config => { writeFileSync(file, JSON.stringify(checkConfig(config), null, 2) + '\n', { mode: 0o600 }); chmodSync(file, 0o600); };

if (args.includes('--key-stdin')) {
  const key = readFileSync(0, 'utf8').trim();
  save({ ...(loadConfig(file) || {}), key }); console.log(`Saved the key to ${file}.`);
} else if (!existsSync(file)) { save({ url: 'http://127.0.0.1:8642', key: randomBytes(32).toString('hex') }); console.log(`Created ${file} with a new key.`); }
else console.log(`${file} already exists; keeping its key.`);

const env = option('--hermes-env');
if (env) {
  const current = existsSync(env) ? readFileSync(env, 'utf8') : '';
  if (/^\s*(export\s+)?API_SERVER_(KEY|ENABLED)\s*=/m.test(current)) { console.error(`${env} already configures the API server. Edit it by hand, then store its key with --key-stdin.`); process.exit(1); }
  const { url, key } = loadConfig(file), port = new URL(url).port || '8642';
  appendFileSync(env, `${current && !current.endsWith('\n') ? '\n' : ''}# Still companion (experiment "Hermes from home")\nAPI_SERVER_ENABLED=true\nAPI_SERVER_HOST=127.0.0.1\nAPI_SERVER_PORT=${port}\nAPI_SERVER_KEY=${key}\n`);
  console.log(`Appended API_SERVER_ENABLED/HOST/PORT/KEY to ${env}. Restart the Hermes gateway to start its API server.`);
}

if (args.includes('--check')) {
  const { url, key } = loadConfig(file);
  try {
    const r = await fetch(url + '/v1/models', { headers: { Authorization: 'Bearer ' + key }, signal: AbortSignal.timeout(5000) });
    console.log(r.ok ? `Hermes accepts the key at ${url}.` : `Hermes answered ${r.status} at ${url}${r.status === 401 ? ' (the key doesn’t match API_SERVER_KEY)' : ''}.`); process.exitCode = r.ok ? 0 : 1;
  } catch { console.log(`Nothing answers at ${url}. Is the Hermes gateway running with API_SERVER_ENABLED=true?`); process.exitCode = 1; }
}
