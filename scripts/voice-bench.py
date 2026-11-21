#!/usr/bin/env python3
"""The on-device half of the dictation benchmark (driven by scripts/voice-bench.mjs; see docs/implementation.md).

Runs a WAV through Still's speech paths on the Mac, with sherpa-onnx and the same pinned Parakeet TDT 0.6B v3 int8
and Silero VAD files the phone uses:

  a_gate    the old composer path (before 0.9.9): the level gate (Speech.in, 0.035), then Parakeet on the raw whole clip
  a_cutter  the old home and report path (before 0.9.9): Listen.Cutter's level-gated phrases, each transcribed raw, joined
  b         today's path: Silero VAD (boosted by the gain so far) keeps the speech (Vad.Tracker/Clip), one fixed gain
            (Conditioning) for the whole clip, decoded in chunks of at most 30 s cut at pauses, joined

Each line of the input (stdin) is {"id", "wav"} JSON; each line of the output is {"id", "variant", "text", "ms", ...}.
`--clip-dir DIR` also writes variant b's kept speech (raw, never conditioned) as DIR/<id>.wav, which is what the
phone's cloud tier uploads. `--self-test FIXTURE` checks these ports against scripts/fixtures/voice-bench-cases.json,
which the Java unit test VoiceBenchFixtureTest checks against Still's own classes.

Line-for-line ports of android/app/src/main/java/dev/still/launcher/{Speech,Conditioning,Vad,Dictation}.java and,
for the old paths, of Speech.java and Listen.java at 098be93^1. Known divergences (documented in implementation.md):
float64 arithmetic where Java uses float32; Silero is scored with onnxruntime on the same model file, since the Python
sherpa-onnx has no per-window compute(); the old cutter is stepped per 100 ms chunk instead of polled every 150 ms.
"""
import argparse, json, math, os, sys, time, wave

RATE = 16000

# ---- Speech.java (today) ----
WINDOW = 512
THRESHOLD, NEGATIVE = 0.3, 0.15
MIN_VOICED = 8
MIN_SILENCE = RATE * 6 // 10
PAD = RATE * 45 // 100
VOICE = 0.035
NONE, ONSET, CONFIRMED, END, DROPPED = 0, 1, 2, 3, 4


class Speech:
    def __init__(self):
        self.position = 0; self.start = -1; self.silent_since = -1; self.confirmed = False
        self.ended_start = -1; self.ended_end = -1; self.speech = 0; self.voiced = 0; self.heard = False

    def window(self, score):
        frm = self.position; self.position += WINDOW
        if self.start < 0:
            if score < THRESHOLD: return NONE
            self.start = frm; self.voiced = 1; self.silent_since = -1; self.confirmed = False; return ONSET
        if score >= THRESHOLD:
            self.silent_since = -1
            self.voiced += 1
            if self.voiced >= MIN_VOICED and not self.confirmed: self.confirmed = True; self.heard = True; return CONFIRMED
            return NONE
        if score < NEGATIVE and self.silent_since < 0: self.silent_since = frm
        return self._close(self.silent_since) if self.silent_since >= 0 and self.position - self.silent_since >= MIN_SILENCE else NONE

    def finish(self):
        return NONE if self.start < 0 else self._close(self.silent_since if self.silent_since >= 0 else self.position)

    def _close(self, end):
        event = DROPPED
        if self.confirmed: self.ended_start = self.start; self.ended_end = end; self.speech += end - self.start; event = END
        self.start = -1; self.silent_since = -1; self.confirmed = False; self.voiced = 0; return event

    def speaking(self): return self.start >= 0 and self.confirmed
    def seconds(self): return self.speech / RATE


def level(samples, frm=0, to=None):
    """Speech.level: RMS on the recorder's scale (1.0 at about -15 dBFS)."""
    to = len(samples) if to is None else to
    if to <= frm: return 0.0
    s = 0.0
    for i in range(frm, to): s += samples[i] * samples[i]
    return min(1.0, math.sqrt(s / (to - frm)) * 32768 / 6000)


def level_np(x):
    import numpy as np
    return 0.0 if len(x) == 0 else min(1.0, float(np.sqrt(np.mean(np.asarray(x, dtype=np.float64) ** 2))) * 32768 / 6000)


# ---- Conditioning.java ----
FRAME = RATE // 50
TARGET, MAX_GAIN, KNEE = 0.85, 8.0, 0.7
SILENT = 0.001
PERCENTILE = 0.98


def gain(lvl): return 1.0 if lvl < SILENT else max(1.0, min(MAX_GAIN, TARGET / lvl))


def limit(v):
    a = abs(v)
    if a <= KNEE: return v
    r = 1 - KNEE; return math.copysign(KNEE + r * math.tanh((a - KNEE) / r), v)


def limit_np(x):
    import numpy as np
    r = 1 - KNEE; a = np.abs(x)
    return np.where(a <= KNEE, x, np.sign(x) * (KNEE + r * np.tanh((a - KNEE) / r))).astype(np.float32)


def condition(samples, g):
    """Conditioning.apply: DC removed, gain, tanh limiter above the knee. A copy."""
    import numpy as np
    x = np.asarray(samples, dtype=np.float32)
    dc = float(np.sum(x, dtype=np.float64) / len(x)) if len(x) else 0.0
    return limit_np((x - np.float32(dc)) * np.float32(g))


class Meter:
    """Conditioning.Meter: frame peaks (half the peak-to-peak swing) in 400 log bins from SILENT to 1."""
    BINS = 400; DECADES = 3

    def __init__(self):
        self.bins = [0] * self.BINS; self.count = 0; self.audible = 0
        self.hi = -math.inf; self.lo = math.inf; self.in_frame = 0

    def add(self, samples):
        # Whole frames at once with numpy, the remainder sample by sample; same frame boundaries as the Java loop.
        import numpy as np
        x = np.asarray(samples, dtype=np.float32); i = 0; n = len(x)
        if self.in_frame:
            take = min(n, FRAME - self.in_frame)
            if take: self.hi = max(self.hi, float(x[:take].max())); self.lo = min(self.lo, float(x[:take].min()))
            self.in_frame += take; i = take
            if self.in_frame == FRAME: self._push((self.hi - self.lo) / 2); self.hi = -math.inf; self.lo = math.inf; self.in_frame = 0
        whole = (n - i) // FRAME
        if whole:
            f = x[i:i + whole * FRAME].reshape(whole, FRAME)
            for p in ((f.max(1) - f.min(1)) / 2).tolist(): self._push(p)
            i += whole * FRAME
        if i < n:
            self.hi = max(self.hi, float(x[i:].max())); self.lo = min(self.lo, float(x[i:].min())); self.in_frame += n - i

    def _push(self, peak):
        self.count += 1
        if peak < SILENT: return
        b = int(math.log10(peak / SILENT) / self.DECADES * self.BINS); self.bins[min(self.BINS - 1, b)] += 1; self.audible += 1

    def level(self):
        if self.audible == 0: return 0.0
        rank = int(math.floor(PERCENTILE * (self.audible - 1))); seen = 0
        for b in range(self.BINS):
            seen += self.bins[b]
            if seen > rank: return SILENT * 10 ** ((b + 0.5) * self.DECADES / self.BINS)
        return 1.0


# ---- Silero through onnxruntime (the phone: sherpa-onnx Vad.compute on the same file) ----
class Silero:
    def __init__(self, path):
        import numpy as np, onnxruntime as ort
        o = ort.SessionOptions(); o.intra_op_num_threads = 1; o.inter_op_num_threads = 1
        self.np = np; self.s = ort.InferenceSession(path, o, providers=['CPUExecutionProvider'])
        names = [i.name for i in self.s.get_inputs()]
        if names != ['x', 'h', 'c']: raise SystemExit('Unexpected Silero model inputs %s; expected the sherpa-onnx silero_vad.onnx.' % names)
        self.h = np.zeros((2, 1, 64), np.float32); self.c = np.zeros((2, 1, 64), np.float32)

    def score(self, window):
        p, self.h, self.c = self.s.run(None, {'x': self.np.asarray(window, self.np.float32).reshape(1, WINDOW), 'h': self.h, 'c': self.c})
        return float(p.reshape(-1)[0])


def boosted_scorer(silero):
    """Vad.scorer: Silero hears the window boosted by the gain of everything so far (this window included)."""
    meter = Meter()
    def score(w):
        meter.add(w); g = gain(meter.level())
        return silero.score(limit_np(w * g))
    return score


def level_scorer(w): return 1.0 if level_np(w) >= VOICE else 0.0  # Vad.LEVEL, the fallback.


# ---- Vad.Clip and Vad.Tracker ----
MAX_GAP = RATE * 2


class Clip:
    def __init__(self):
        self.parts = []; self.length = 0; self.kept_up_to = -1; self.pauses = []; self.meter = Meter(); self.speech_seconds = 0.0

    def begin(self, start):
        frm = max(0, start - PAD)
        if self.kept_up_to < 0: self.kept_up_to = frm; return
        if frm <= self.kept_up_to: return
        gap = frm - self.kept_up_to
        if gap <= MAX_GAP: self.pauses.append((self.length + gap // 2, gap + 2 * PAD))
        else: self.pauses.append((self.length, gap + 2 * PAD)); self.kept_up_to = frm

    def append(self, samples, to):
        import numpy as np
        pcm = np.clip(np.floor(np.asarray(samples, np.float64) * 32768 + 0.5), -32768, 32767).astype(np.int16)  # Math.round
        self.parts.append(pcm); self.length += len(pcm); self.meter.add(samples); self.kept_up_to = to

    def pcm(self):
        import numpy as np
        return np.concatenate(self.parts) if self.parts else np.zeros(0, np.int16)

    def gain(self): return gain(self.meter.level())

    def chunks(self, longest):
        out = []; at = 0
        while self.length - at > longest:
            cut = at + longest; best = -1
            for p0, p1 in self.pauses:
                if at + longest // 3 < p0 <= at + longest and p1 > best: best = p1; cut = p0
            out.append((at, cut)); at = cut
        if self.length > at: out.append((at, self.length))
        return out


def track(x, scorer):
    """Vad.track on a whole clip: Tracker.scan then finish. Returns the Clip and the Speech."""
    speech = Speech(); clip = Clip(); scanned = 0; n = len(x)
    def keep(to):
        if to > clip.kept_up_to: clip.append(x[clip.kept_up_to:min(to, n)], to)
    while scanned + WINDOW <= n:
        w = x[scanned:scanned + WINDOW]
        event = speech.window(scorer(w)); scanned += WINDOW
        if event == CONFIRMED: clip.begin(speech.start)
        if event == END:
            keep(min(scanned, speech.ended_end + PAD)); clip.speech_seconds = speech.seconds()
        elif speech.speaking():
            keep(min(scanned, speech.silent_since + PAD) if speech.silent_since >= 0 else scanned)
    if speech.finish() == END: keep(min(n, speech.ended_end + PAD))
    clip.speech_seconds = speech.seconds()
    return clip, speech


# ---- The old paths (098be93^1) ----
CHUNK = RATE // 10
MIN_CHUNKS = 3


def old_speech_in(x):
    """Speech.in (old): at least 3 chunks of 100 ms (the last may be short) at the voice level."""
    voiced = 0
    for at in range(0, len(x), CHUNK):
        if level_np(x[at:min(len(x), at + CHUNK)]) >= VOICE: voiced += 1
    return voiced >= MIN_CHUNKS


def old_cutter(x, transcribe):
    """Listen.run with Listen.Cutter (old): phrases at pauses of 0.7 s, or 14 s; quiet phrases dropped; texts joined."""
    PAUSE, TAIL, PREROLL, QUIET_KEPT, LONGEST = RATE * 7 // 10, RATE // 4, RATE * 3 // 10, RATE, RATE * 14
    st = {'start': 0, 'last': -1, 'voiced': False, 'vc': 0, 'scanned': 0}; heard = []; phrases = 0
    def phrase(at):
        nonlocal phrases
        if st['vc'] >= MIN_CHUNKS:
            seg = x[st['start']:at]
            text = transcribe(seg).strip() if old_speech_in(seg) else ''  # Dictation.transcribe(c, samples, false) gates again.
            phrases += 1
            if text: heard.append(text)
        st.update(start=at, voiced=False, last=-1, vc=0)
    n = len(x)
    while st['scanned'] + CHUNK <= n:
        end = st['scanned'] + CHUNK; lv = level_np(x[st['scanned']:end]); st['scanned'] = end
        if lv >= VOICE: st.update(voiced=True, last=end); st['vc'] += 1
        elif not st['voiced'] and end - st['start'] > QUIET_KEPT: st['start'] = end - PREROLL
        if st['voiced']:  # cut(length), polled as each chunk arrives
            if end - st['last'] >= PAUSE: phrase(min(end, st['last'] + TAIL))
            elif end - st['start'] >= LONGEST: phrase(end)
    if st['voiced']: phrase(n)
    return ' '.join(heard), phrases


# ---- Running it ----
def load_wav(path):
    import numpy as np
    with wave.open(path) as w:
        if w.getnchannels() != 1 or w.getframerate() != RATE or w.getsampwidth() != 2: raise ValueError('%s: not 16 kHz mono 16-bit' % path)
        return (np.frombuffer(w.readframes(w.getnframes()), dtype='<i2').astype(np.float32) / 32768)


def save_wav(path, pcm):
    with wave.open(path, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm.astype('<i2').tobytes())


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--models', help='folder with encoder/decoder/joiner.int8.onnx, tokens.txt and silero_vad.onnx')
    ap.add_argument('--variants', default='a_gate,a_cutter,b')
    ap.add_argument('--clip-dir'); ap.add_argument('--threads', type=int, default=4)
    ap.add_argument('--self-test', metavar='FIXTURE')
    args = ap.parse_args()
    if args.self_test: return self_test(args.self_test)
    import numpy as np, sherpa_onnx
    m = args.models
    rec = sherpa_onnx.OfflineRecognizer.from_transducer(encoder=m + '/encoder.int8.onnx', decoder=m + '/decoder.int8.onnx', joiner=m + '/joiner.int8.onnx',
                                                        tokens=m + '/tokens.txt', model_type='nemo_transducer', num_threads=args.threads)
    def decode(samples):  # Dictation.decode
        if len(samples) == 0: return ''
        s = rec.create_stream(); s.accept_waveform(RATE, np.asarray(samples, np.float32)); rec.decode_stream(s); return s.result.text.strip()
    variants = args.variants.split(',')
    for line in sys.stdin:
        if not line.strip(): continue
        job = json.loads(line); x = load_wav(job['wav']); seconds = len(x) / RATE
        def out(variant, text, ms, **extra): print(json.dumps({'id': job['id'], 'variant': variant, 'text': text, 'ms': round(ms), 'seconds': round(seconds, 2), **extra}), flush=True)
        if 'a_gate' in variants:
            t = time.perf_counter(); ok = old_speech_in(x); text = decode(x) if ok else ''
            out('a_gate', text, (time.perf_counter() - t) * 1000, gated=not ok)
        if 'a_cutter' in variants:
            t = time.perf_counter(); text, phrases = old_cutter(x, decode)
            out('a_cutter', text, (time.perf_counter() - t) * 1000, phrases=phrases)
        if 'b' in variants:
            t = time.perf_counter(); clip, _ = track(x, boosted_scorer(Silero(m + '/silero_vad.onnx'))); vad_ms = (time.perf_counter() - t) * 1000
            parts = []; g = clip.gain(); chunks = clip.chunks(RATE * 30)
            if clip.length:
                pcm = clip.pcm().astype(np.float32) / 32768
                for a, b in chunks:
                    p = decode(condition(pcm[a:b], g))
                    if p: parts.append(p)
            if args.clip_dir and clip.length: save_wav(os.path.join(args.clip_dir, job['id'] + '.wav'), clip.pcm())
            out('b', ' '.join(parts), (time.perf_counter() - t) * 1000, vadMs=round(vad_ms), keptSeconds=round(clip.length / RATE, 2),
                speechSeconds=round(clip.speech_seconds, 2), gain=round(g, 2), chunks=len(chunks) if clip.length else 0, silent=clip.length == 0)


def self_test(path):
    """Checks the ports against the shared fixture (the same one VoiceBenchFixtureTest checks Still's Java against)."""
    import numpy as np
    f = json.load(open(path)); failures = 0
    for case in f['speech']:
        s = Speech(); events = [s.window(v) for v in case['scores']]; events.append(s.finish())
        got = {'events': events, 'seconds': round(s.seconds(), 4), 'heard': s.heard}
        want = {k: case[k] for k in got}
        if got != want: failures += 1; print('speech', case['name'], 'got', got, 'want', want)
    for case in f['tracker']:
        x = np.zeros(len(case['scores']) * WINDOW + case.get('tail', 0), np.float32)
        it = iter(case['scores'])
        clip, _ = track(x, lambda w: next(it))
        got = {'length': clip.length, 'pauses': [list(p) for p in clip.pauses], 'speechSeconds': round(clip.speech_seconds, 4), 'chunks': [list(c) for c in clip.chunks(case['longest'])]}
        want = {k: case[k] for k in got}
        if got != want: failures += 1; print('tracker', case['name'], 'got', got, 'want', want)
    for case in f['conditioning']:
        t = np.arange(case['samples'])
        x = (case['amplitude'] * np.sin(2 * np.pi * case['hz'] * t / RATE) + case.get('dc', 0)).astype(np.float32)
        m = Meter(); m.add(x); lv = m.level(); g = gain(lv); y = condition(x, g)
        got = {'level': lv, 'gain': g, 'peak': float(np.max(np.abs(y)))}
        for k in got:
            if abs(got[k] - case[k]) > 1e-4 * max(1, abs(case[k])): failures += 1; print('conditioning', case['name'], k, got[k], 'want', case[k])
    for case in f.get('oldGate', []):
        x = (case['amplitude'] * np.sin(2 * np.pi * 220 * np.arange(case['samples']) / RATE)).astype(np.float32)
        if old_speech_in(x) != case['heard']: failures += 1; print('oldGate', case['name'], 'want', case['heard'])
    print('voice-bench.py self-test:', 'ok' if not failures else '%d failures' % failures)
    sys.exit(1 if failures else 0)


if __name__ == '__main__':
    main()
