// The phone's vocabulary pass (android/.../Vocabulary.java) for the Mac benchmark, line for line. Vocabulary.java is
// itself a port of T3 Code's apps/server/src/speech/customWords.ts (https://github.com/pingdotgg/t3code, MIT,
// Copyright (c) 2026 T3 Tools Inc.; the licence text is in Vocabulary.java) with Still's two guards (the limited
// Soundex boost and caseOnly). scripts/fixtures/voice-bench-cases.json holds cases both this file and
// VoiceBenchFixtureTest check, so the two can't drift apart unnoticed.
//
// Known divergences, none of which a transcript is likely to hit: JS \s and trim() include a few more Unicode spaces
// than Java's; a letter whose upper case is two letters (ß) is never "already upper case" in Java but can be in JS.

export const MAX_TERMS = 100, MAX_ALIASES = 8, MAX_LENGTH = 50, MATCH_THRESHOLD = 0.18, BOOST_MIN_LETTERS = 5, BOOST_MAX_DISTANCE = 0.25;

const normalizeWord = w => w == null ? '' : String(w).replace(/\s+/g, ' ').trim();

/** Collapses spaces; drops empty, over-long and repeated spellings (ignoring case); at most 8 aliases and 100 terms. */
export function normalize(entries) {
  const seen = new Set(), out = [];
  for (const entry of entries || []) {
    const preferred = normalizeWord(entry.term), key = preferred.toLowerCase();
    if (!preferred || preferred.length > MAX_LENGTH || seen.has(key)) continue;
    seen.add(key);
    const aliases = [];
    for (const alias of entry.aliases || []) {
      const value = normalizeWord(alias), aliasKey = value.toLowerCase();
      if (!value || value.length > MAX_LENGTH || seen.has(aliasKey)) continue;
      seen.add(aliasKey); aliases.push(value);
    }
    out.push({ term: preferred, aliases: aliases.slice(0, MAX_ALIASES) });
    if (out.length === MAX_TERMS) break;
  }
  return out;
}

const UNSPACED = '\\p{Script=Han}\\p{Script=Hiragana}\\p{Script=Katakana}';
const LETTER = `[[\\p{L}\\p{M}\\p{N}]--[${UNSPACED}]]`;
const WORD_CHARACTER = `[[\\p{L}\\p{M}\\p{N}\\p{Pc}]--[${UNSPACED}]]`;
const TOKEN = new RegExp(`${LETTER}(?:[^\\s\\p{Z}${UNSPACED}]*${LETTER})?`, 'gv');
const WORDLIKE = /^[\p{L}\p{M}\p{N}'’-]+$/u, JOINER = /^[\t\p{Zs}]+$/u;
const ASCII_KEY = /^[a-z0-9]+$/i, ALPHA = /^[a-z]+$/i;
const POSSESSIVE = /['’]s$/iu, INNER_POSSESSIVE = /['’]s(?=[\s\p{Z}])/giu;
const quote = s => s.replace(/[\\^$.*+?()[\]{}|/]/g, '\\$&');

/** Letters and digits only, lowercased: "Git-Hub's" → "githubs". */
export const matchKey = value => Array.from(value).filter(c => /[\p{L}\p{N}]/u.test(c)).join('').toLowerCase();

export function soundex(value) {
  const upper = value.toUpperCase(); if (!upper) return '000';
  const code = c => 'BFPV'.includes(c) ? '1' : 'CGJKQSXZ'.includes(c) ? '2' : 'DT'.includes(c) ? '3' : c === 'L' ? '4' : 'MN'.includes(c) ? '5' : c === 'R' ? '6' : '0';
  let previous = code(upper[0]), result = upper[0];
  for (let i = 1; i < upper.length; i++) { const next = code(upper[i]); if (next !== '0' && next !== previous) result += next; previous = next; }
  return (result + '000').slice(0, 4);
}

export function editDistance(left, right) {
  let previous = Array.from({ length: right.length + 1 }, (_, i) => i);
  for (let l = 0; l < left.length; l++) {
    const current = [l + 1];
    for (let r = 0; r < right.length; r++) current[r + 1] = Math.min(current[r] + 1, previous[r + 1] + 1, previous[r] + (left[l] === right[r] ? 0 : 1));
    previous = current;
  }
  return previous[right.length];
}

const isLetter = c => /\p{L}/u.test(c), upper = c => c.toUpperCase();
export function preserveCase(original, replacement) {
  const letters = Array.from(original).filter(isLetter);
  if (!letters.length) return replacement;
  if (letters.every(c => c === upper(c))) return replacement.toUpperCase();
  if (letters[0] === upper(letters[0]) && replacement) { const [first, ...rest] = Array.from(replacement); return upper(first) + rest.join(''); }
  return replacement;
}

export function caseOnly(heard, term) {
  if (heard.toLowerCase() !== term.toLowerCase() || !term || /\s/u.test(term)) return false;
  const [first, ...rest] = Array.from(term.toLowerCase());
  return term === upper(first) + rest.join('');
}

function keys(words) {
  const out = [];
  for (const word of words) {
    const sources = [word]; if (word.includes('&')) sources.push(word.replaceAll('&', ' and '));
    const set = new Set();
    for (const source of sources) {
      const key = matchKey(source), lostSymbols = key !== source.replace(/\s+/g, '').toLowerCase();
      if (!(key.length < 2 && lostSymbols)) set.add(key);
    }
    for (const key of set) if (ASCII_KEY.test(key)) out.push({ word, key });
  }
  return out;
}
const innerPossessives = v => (v.match(INNER_POSSESSIVE) || []).length;

function bestMatch(phrase, list, count) {
  const key = matchKey(phrase), m = phrase.match(POSSESSIVE), suffix = m ? m[0] : '';
  const stem = suffix ? key.slice(0, Math.max(0, key.length - 1)) : key;
  if (!ASCII_KEY.test(stem) || stem.length > MAX_LENGTH) return null;
  const inner = innerPossessives(phrase); let best = null;
  for (const custom of list) {
    if (inner > 0 && inner > innerPossessives(custom.word)) continue;
    const keepSuffix = !!suffix && !POSSESSIVE.test(custom.word), candidate = keepSuffix ? stem : key;
    if (Math.min(candidate.length, custom.key.length) < 4 && candidate !== custom.key) continue;
    const longest = Math.max(candidate.length, custom.key.length);
    if (Math.abs(candidate.length - custom.key.length) > Math.max(longest * 0.25, 2)) continue;
    const distance = editDistance(candidate, custom.key) / longest;
    const phonetic = ALPHA.test(candidate) && ALPHA.test(custom.key) && Math.min(candidate.length, custom.key.length) >= BOOST_MIN_LETTERS && distance <= BOOST_MAX_DISTANCE;
    const score = phonetic && soundex(candidate) === soundex(custom.key) ? distance * 0.3 : distance;
    if (score < MATCH_THRESHOLD && (!best || score < best.score)) best = { word: custom.word, score, suffix: keepSuffix ? suffix : '', count };
  }
  return best;
}

function fuzzy(text, list) {
  if (!list.length || !text) return text;
  const tokens = [...text.matchAll(TOKEN)].filter(m => WORDLIKE.test(m[0])).map(m => [m.index, m.index + m[0].length]);
  let out = '', cursor = 0;
  for (let index = 0; index < tokens.length;) {
    let best = null;
    windows: for (let count = Math.min(4, tokens.length - index); count >= 1; count--) {
      for (let k = index; k < index + count - 1; k++) if (!JOINER.test(text.slice(tokens[k][1], tokens[k + 1][0]))) continue windows;
      const match = bestMatch(text.slice(tokens[index][0], tokens[index + count - 1][1]), list, count);
      if (match && (!best || match.score < best.score || (match.score === best.score && count < best.count))) best = match;
    }
    if (!best) { index++; continue; }
    const first = tokens[index], heard = text.slice(first[0], tokens[index + best.count - 1][1]);
    if (caseOnly(heard.slice(0, heard.length - best.suffix.length), best.word)) { index += best.count; continue; }
    out += text.slice(cursor, first[0]) + preserveCase(text.slice(first[0], first[1]), best.word) + best.suffix;
    cursor = tokens[index + best.count - 1][1]; index += best.count;
  }
  return out + text.slice(cursor);
}

/** The corrector for a vocabulary: exact aliases and terms first; the text between them fuzzy-matched against the terms. */
export function corrector(dictionary) {
  dictionary = normalize(dictionary);
  const list = keys(dictionary.map(e => e.term)), fz = t => fuzzy(t, list);
  const spellings = [];
  for (const e of dictionary) { spellings.push([e.term, e.term]); for (const a of e.aliases) spellings.push([a, e.term]); }
  if (!spellings.length) return fz;
  spellings.sort((l, r) => r[0].length - l[0].length); // Stable, as Java's List.sort: longest first.
  const lookup = new Map(); for (const [s, t] of spellings) lookup.set(s.toLowerCase(), t); // Later (shorter-or-equal) spellings win a tie, as Java's put.
  const exact = new RegExp(`(?<!${WORD_CHARACTER})(?:${spellings.map(s => quote(s[0])).join('|')})(?!${WORD_CHARACTER})`, 'giv');
  return text => {
    if (text == null) return text;
    let out = '', cursor = 0;
    for (const m of text.matchAll(exact)) {
      out += fz(text.slice(cursor, m.index));
      const term = lookup.get(m[0].toLowerCase());
      out += term != null && !caseOnly(m[0], term) ? term : m[0]; cursor = m.index + m[0].length;
    }
    return out + fz(text.slice(cursor));
  };
}
export const apply = (entries, text) => corrector(entries)(text);

/** "- Tailscale (may be heard as: tail scale, tales)" per term, for the clean-up prompt. */
export const promptLines = entries => entries.map(e => '- ' + e.term + (e.aliases.length ? ' (may be heard as: ' + e.aliases.join(', ') + ')' : '')).join('\n').trim();
