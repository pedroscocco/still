import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { apply, normalize } from '../../scripts/bench/vocabulary.mjs';
import { wer, words, vocabularyHits, cleanupInstructions } from '../../scripts/voice-bench.mjs';

const fixture = JSON.parse(readFileSync(new URL('../../scripts/fixtures/voice-bench-cases.json', import.meta.url), 'utf8'));

test('the bench vocabulary pass matches the phone (shared fixture, also checked by VoiceBenchFixtureTest)', () => {
  for (const group of fixture.vocabulary) for (const [input, want] of group.cases) assert.equal(apply(group.entries, input), want, group.name);
  assert.deepEqual(normalize([{ term: '  Tail   scale ', aliases: ['tale  scale', 'TAIL SCALE'] }, { term: 'tail scale', aliases: [] }]), [{ term: 'Tail scale', aliases: ['tale scale'] }]);
});

test('word error rate ignores case and punctuation, counts substitutions, insertions and deletions', () => {
  assert.deepEqual(words('Text Marta, that I’m late!'), ['text', 'marta', 'that', "i'm", 'late']);
  assert.equal(wer('Text Marta that I will be late', 'text marta that i will be late.').errors, 0);
  const r = wer('Text Marta that I will be late', 'Text smart that I be late tonight');
  assert.equal(r.words, 7); assert.equal(r.errors, 3); // marta→smart, will deleted, tonight inserted.
  assert.equal(wer('', 'anything').errors, 1);
});

test('vocabulary hits count terms in the reference written right in the transcript', () => {
  const v = [{ term: 'Marta', aliases: [] }, { term: 'Tailscale', aliases: ['tail scale'] }];
  assert.deepEqual(vocabularyHits(v, 'Text Marta, then Marta again about Tailscale.', 'Text Marta then Martha again about tail scale.'), { hits: 1, total: 3 });
  assert.deepEqual(vocabularyHits(v, 'Nothing here.', 'Nothing here.'), { hits: 0, total: 0 });
});

test('the clean-up prompt is read from Cleanup.java, vocabulary included', () => {
  const plain = cleanupInstructions([]), withWords = cleanupInstructions([{ term: 'Tailscale', aliases: ['tail scale'] }]);
  assert.ok(plain.startsWith('You clean up speech-to-text dictation on a phone.')); assert.ok(plain.includes('never to answer'));
  assert.ok(!plain.includes('Vocabulary:')); assert.ok(withWords.endsWith('\n- Tailscale (may be heard as: tail scale)'));
  assert.ok(plain.includes('"Thursday, no wait, Friday" becomes "Friday"'));
});
