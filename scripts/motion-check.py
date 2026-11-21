#!/usr/bin/env python3
"""Check an animation in Still frame by frame: track an edge, plot position and speed, flag what isn't calm.

Three sources, same analysis (see .claude/skills/check-motion/SKILL.md):

    # A video (one Pedro sends, or any screen recording): probe a 1-px column at x=1000 and track the first row,
    # from y=150 down, that is brighter than 238 (the sheet's top edge).
    python3 scripts/motion-check.py video.mp4 --probe x=1000 --from 150 --brighter 238 --out /tmp/motion

    # Record on your own emulator while running device shell commands, then analyse the video and gfxinfo.
    ANDROID_SERIAL=emulator-5560 python3 scripts/motion-check.py --record \
        --do "input swipe 540 1700 540 1100 160" --do "sleep 1.5" --do "input keyevent BACK" --do "sleep 1" \
        --probe x=1000 --from 150 --brighter 238 --out /tmp/motion

    # The debug build's own per-frame trace (Motion.trace, tag StillMotion): exact values the app drew each vsync.
    ... --record --trace ...      (or --trace-only: no video, just the trace and gfxinfo)

Add --slow 5 to scale every animation (Still's and the keyboard's) by 5 while recording; times are divided back,
so a slow emulator gets five times the samples per curve.

Needs Python 3.9+ and ffmpeg/ffprobe for videos; no Python packages. Writes NAME.png (position and speed),
NAME-sheet.png (contact sheet), NAME.csv and NAME.txt (the report, also printed) under --out.
"""
import argparse, csv, json, math, os, pathlib, re, shlex, struct, subprocess, sys, time, zlib

ADB = os.environ.get('ADB', 'adb')

# ---------------------------------------------------------------- sources

def frame_times(video):
    out = subprocess.check_output(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time,best_effort_timestamp_time', '-of', 'csv=p=0', str(video)], text=True)
    times = []
    for line in out.split():
        vals = [v for v in line.split(',') if v and v != 'N/A']
        if vals: times.append(float(vals[0]))
    return times

def video_size(video):
    s = json.loads(subprocess.check_output(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width,height', '-of', 'json', str(video)]))['streams'][0]
    return s['width'], s['height']

def probe_lines(video, axis, at):
    """One grayscale line per frame: the column x=at (axis 'x') or the row y=at (axis 'y')."""
    w, h = video_size(video)
    crop, n = (f'crop=1:{h}:{at}:0', h) if axis == 'x' else (f'crop={w}:1:0:{at}', w)
    raw = subprocess.check_output(['ffmpeg', '-v', 'error', '-i', str(video), '-fps_mode', 'passthrough', '-vf', 'format=gray,' + crop, '-f', 'rawvideo', '-'])
    return [raw[i:i + n] for i in range(0, len(raw) - n + 1, n)], (w, h)

def edge(line, start, brighter=None, darker=None, last=False):
    idx = range(len(line) - 1, start - 1, -1) if last else range(start, len(line))
    for i in idx:
        v = line[i]
        if (brighter is not None and v > brighter) or (darker is not None and v < darker): return i
    return None

def adb(*args, **kw): return subprocess.run([ADB, *args], check=True, capture_output=True, text=kw.get('text', True)).stdout

def record(args, outdir):
    serial = os.environ.get('ANDROID_SERIAL', '')
    if not serial.startswith('emulator-'): sys.exit('Set ANDROID_SERIAL to your own emulator (emulator-5556 or above); never record a personal phone this way.')
    old = {}
    if args.slow != 1:
        for k in ('animator_duration_scale', 'window_animation_scale', 'transition_animation_scale'):
            old[k] = adb('shell', 'settings', 'get', 'global', k).strip(); adb('shell', 'settings', 'put', 'global', k, str(args.slow))
    try:
        adb('shell', 'dumpsys', 'gfxinfo', args.pkg, 'reset'); adb('logcat', '-c')
        rec = None
        if not args.trace_only:
            adb('shell', 'rm', '-f', '/sdcard/still-motion.mp4')
            rec = subprocess.Popen([ADB, 'shell', 'screenrecord', '--bit-rate', '24000000', '--time-limit', '60', '/sdcard/still-motion.mp4'])
            time.sleep(1.2)  # screenrecord needs a moment before the first frame
        for cmd in args.do: subprocess.run([ADB, 'shell', cmd], check=True)
        time.sleep(0.6)
        if rec:
            subprocess.run([ADB, 'shell', 'pkill', '-INT', 'screenrecord']); rec.wait(timeout=20)
            for _ in range(20):  # The file is finished only once screenrecord has exited on the device.
                if subprocess.run([ADB, 'shell', 'pidof', 'screenrecord'], capture_output=True).returncode != 0: break
                time.sleep(0.5)
            time.sleep(0.5); video = outdir / f'{args.name}.mp4'
            for attempt in range(5):
                r = subprocess.run([ADB, 'pull', '/sdcard/still-motion.mp4', str(video)], capture_output=True, text=True)
                if r.returncode == 0: break
                time.sleep(1)
            else: sys.exit('Could not pull the recording: ' + r.stderr.strip())
        else: video = None
        gfx = adb('shell', 'dumpsys', 'gfxinfo', args.pkg, 'framestats')
        trace = adb('logcat', '-d', '-v', 'raw', '-s', 'StillMotion:D') if args.trace or args.trace_only else ''
    finally:
        for k, v in old.items(): adb('shell', 'settings', 'put', 'global', k, '1' if v in ('', 'null') else v)
    return video, gfx, trace

def parse_trace(text):
    """Lines 'name t_ns value' from Motion.trace -> {name: [(t_s, value)]}."""
    series = {}
    for line in text.splitlines():
        m = re.match(r'\s*(\S+) (\d+) (-?[\d.]+)\s*$', line)
        if m: series.setdefault(m.group(1), []).append((int(m.group(2)) / 1e9, float(m.group(3))))
    return series

def gfx_summary(text):
    """The busiest process's block (a package can have several processes; the others render nothing)."""
    blocks = re.split(r'(?=\*\* Graphics info for pid)', text)
    def frames(b):
        m = re.search(r'Total frames rendered: (\d+)', b); return int(m.group(1)) if m else -1
    best = max(blocks, key=frames) if blocks else text
    head = re.search(r'\*\* Graphics info for pid (\d+) \[([^\]]+)\]', best)
    return ([f'process {head.group(2)} (pid {head.group(1)})'] if head else []) + gfx_lines(best)

def gfx_lines(text):
    keys = ['Total frames rendered', 'Janky frames', 'Janky frames (legacy)', '50th percentile', '90th percentile', '95th percentile', '99th percentile', 'Number Missed Vsync', 'Number Slow UI thread', 'Number Slow bitmap uploads', 'Number Slow issue draw commands', 'Number Frame deadline missed']
    lines = [l.strip() for l in text.splitlines() if any(l.strip().startswith(k + ':') for k in keys)]
    seen, out = set(), []
    for l in lines:
        if l not in seen: seen.add(l); out.append(l)
    # framestats rows: Flags,IntendedVsync,...,FrameCompleted (ns)
    rows, cols = [], None
    for l in text.splitlines():
        if l.startswith('Flags,') and 'IntendedVsync' in l: cols = l.strip().strip(',').split(','); continue
        if cols and re.match(r'^\d+,\d+', l):
            v = l.strip().strip(',').split(',')
            if len(v) >= len(cols):
                r = dict(zip(cols, map(int, v[:len(cols)])))
                if r['Flags'] == 0 and r.get('FrameCompleted'): rows.append((r['FrameCompleted'] - r['IntendedVsync']) / 1e6)
        elif cols and l.startswith('---'): cols = None
    if rows:
        slow = [d for d in rows if d > 16.7]
        out.append(f'framestats: {len(rows)} frames, {len(slow)} over 16.7 ms, worst {max(rows):.1f} ms, median {sorted(rows)[len(rows)//2]:.1f} ms')
    return out

# ---------------------------------------------------------------- analysis

def motions(samples, jitter=2.0, rest_ms=150, scale=1.0, split_gaps=False):
    """Splits samples [(t_s, pos or None)] into separate motions: runs of change separated by at least rest_ms of
    stillness, or by frames where the edge isn't found. In a video, a gap with movement across it stays one motion (and
    is flagged); a trace logs every frame while it runs, so a gap there (split_gaps) means it stopped and started again."""
    runs, cur = [], []
    for t, p in samples:
        if p is None or (split_gaps and cur and (t / scale - cur[-1][0]) * 1000 > rest_ms): runs.append(cur); cur = []
        if p is not None: cur.append((t / scale, p))
    runs.append(cur); out = []
    for pts in runs:
        spans, last = [], None
        for i in range(1, len(pts)):
            if abs(pts[i][1] - pts[i - 1][1]) > jitter / 2:
                if last is None or (pts[i - 1][0] - pts[last][0]) * 1000 > rest_ms: spans.append([i - 1, i])
                spans[-1][1] = i; last = i
        out += [pts[a:b + 1] for a, b in spans if b - a >= 2]
    return out

def peaks_by_prominence(vals, min_frac=0.3):
    """Local maxima of |vals| whose prominence is at least min_frac of the largest value."""
    v = [abs(x) for x in vals]; top = max(v, default=0); found = []
    for i in range(len(v)):
        if not ((i == 0 or v[i] > v[i - 1]) and (i == len(v) - 1 or v[i] >= v[i + 1])): continue
        j, lmin = i - 1, v[i]
        while j >= 0 and v[j] <= v[i]: lmin = min(lmin, v[j]); j -= 1
        lbase = lmin if j >= 0 else 0  # Reached the start without anything higher: the motion rose from rest.
        j, rmin = i + 1, v[i]
        while j < len(v) and v[j] <= v[i]: rmin = min(rmin, v[j]); j += 1
        rbase = rmin if j < len(v) else 0
        sad = max(lbase, rbase)
        if v[i] - sad >= min_frac * top: found.append(i)
    return found

def analyse(w, gap_ms=20, jitter=2.0):
    """One motion w: [(t_s, pos)]. Returns (summary, smoothed speeds, flags)."""
    flags, sp = [], []
    for i in range(1, len(w)):
        dt = w[i][0] - w[i - 1][0]; d = w[i][1] - w[i - 1][1]
        sp.append((w[i][0], d / dt if dt > 0 else 0.0, d, dt))
    # Smoothed speed (3-tap over displacement / time, so variable frame rates don't fake spikes).
    sm = []
    for i in range(len(sp)):
        j0, j1 = max(0, i - 1), min(len(sp), i + 2)
        D = sum(s[2] for s in sp[j0:j1]); T = sum(s[3] for s in sp[j0:j1])
        sm.append(D / T if T > 0 else 0.0)
    t0 = w[0][0]
    ms = lambda t: f'{(t - t0) * 1000:.0f} ms'
    for i, (t, v, d, dt) in enumerate(sp):  # Frame gaps while moving (a still screen sends no frames, so only inside motion).
        if dt * 1000 > gap_ms and 0 < i < len(sp) - 1: flags.append(f'gap {dt*1000:.0f} ms before {ms(t)} (moved {d:+.0f} px across it)')
    direction = 0
    for t, v, d, dt in sp:  # Direction flips beyond jitter (an intended overshoot shows here too: judge it).
        if abs(d) <= jitter: continue
        s = 1 if d > 0 else -1
        if direction and s != direction: flags.append(f'direction flip at {ms(t)} ({d:+.0f} px)')
        direction = s
    for i in range(1, len(sp) - 1):  # Stalls: a still frame between moving ones in the same direction.
        if abs(sp[i][2]) <= jitter / 2 and abs(sp[i - 1][2]) > jitter and abs(sp[i + 1][2]) > jitter and (sp[i - 1][2] > 0) == (sp[i + 1][2] > 0):
            flags.append(f'stall at {ms(sp[i][0])} ({sp[i][3]*1000:.0f} ms without moving)')
    for i in range(1, len(sp) - 1):  # Jumps: one frame's speed far above both neighbours.
        v, l, r = abs(sp[i][1]), abs(sp[i - 1][1]), abs(sp[i + 1][1])
        if v > 600 and v > 2.5 * max(l, r, 1): flags.append(f'jump at {ms(sp[i][0])} ({sp[i][2]:+.0f} px in one frame, {v:.0f} px/s vs ~{max(l, r):.0f})')
    # Speed peaks: one calm motion rises (or starts fast) and decays once; a second prominent peak is a double motion.
    pk = peaks_by_prominence(sm, 0.2); peak = max((abs(x) for x in sm), default=0)
    if len(pk) > 1:
        flags.append(f'{len(pk)} speed peaks (one calm motion has 1): ' + ', '.join(f'{abs(sm[i]):.0f} px/s at {ms(sp[i][0])}' for i in pk))
    v = [abs(x) for x in sm]  # Re-acceleration: speed fell (by 30%+) to a low, then climbed well above it again.
    for i in range(1, len(v) - 1):
        if not (v[i] <= v[i - 1] and v[i] < v[i + 1]): continue
        before, after = max(v[:i]), max(v[i + 1:])
        if before >= 1.4 * v[i] and after >= 1.8 * v[i] and after - v[i] >= 0.15 * peak:
            flags.append(f're-acceleration at {ms(sp[i][0])}: slowed from {before:.0f} to {v[i]:.0f} px/s, then up to {after:.0f} (two motions stitched)')
    summary = dict(start=t0, duration_ms=(w[-1][0] - t0) * 1000, travel=w[-1][1] - w[0][1], frames=len(w), peak=peak, peaks=len(pk),
                   worst_gap_ms=max((s[3] for s in sp[1:-1]), default=0) * 1000)
    return summary, list(zip([s[0] for s in sp], sm)), flags

# ---------------------------------------------------------------- drawing (pure Python PNG)

FONT = {  # 3x5 glyphs, rows top to bottom, 3 bits each
    '0': '7555 7', '1': '2622 7', '2': '7174 7', '3': '7171 7', '4': '5571 1', '5': '7471 7', '6': '7475 7', '7': '7111 1', '8': '7575 7', '9': '7571 7',
    '.': '0000 2', '-': '0070 0', '+': '0272 0', '/': '1122 4', ' ': '0000 0', ':': '0202 0', '(': '2444 2', ')': '2111 2', '%': '5124 5',
    'A': '2575 5', 'B': '6565 6', 'C': '3444 3', 'D': '6555 6', 'E': '7464 7', 'F': '7464 4', 'G': '3455 3', 'H': '5575 5', 'I': '7222 7', 'J': '1115 2',
    'K': '5565 5', 'L': '4444 7', 'M': '5775 5', 'N': '6555 5', 'O': '2555 2', 'P': '6564 4', 'Q': '2557 3', 'R': '6565 5', 'S': '3427 6', 'T': '7222 2',
    'U': '5555 7', 'V': '5555 2', 'W': '5577 5', 'X': '5525 5', 'Y': '5522 2', 'Z': '7124 7', '=': '0707 0', ',': '0002 4', '_': '0000 7', '>': '4212 4', '<': '1242 1'}

class Canvas:
    def __init__(self, w, h, bg=(250, 249, 246)):
        self.w, self.h = w, h; self.px = bytearray(bytes(bg) * (w * h))
    def set(self, x, y, c):
        if 0 <= x < self.w and 0 <= y < self.h: i = (y * self.w + x) * 3; self.px[i:i + 3] = bytes(c)
    def rect(self, x0, y0, x1, y1, c):
        for y in range(max(0, int(y0)), min(self.h, int(y1))):
            for x in range(max(0, int(x0)), min(self.w, int(x1))): self.set(x, y, c)
    def line(self, x0, y0, x1, y1, c, width=2):
        n = int(max(abs(x1 - x0), abs(y1 - y0))) + 1
        for k in range(n + 1):
            x = x0 + (x1 - x0) * k / n; y = y0 + (y1 - y0) * k / n
            for dx in range(width):
                for dy in range(width): self.set(int(x) + dx, int(y) + dy, c)
    def text(self, x, y, s, c=(60, 60, 60), size=2):
        for ch in s.upper():
            g = FONT.get(ch, FONT[' ']).replace(' ', '')
            for row, bits in enumerate(g):
                b = int(bits)
                for col in range(3):
                    if b & (4 >> col): self.rect(x + col * size, y + row * size, x + (col + 1) * size, y + (row + 1) * size, c)
            x += 4 * size
    def save(self, path):
        raw = b''.join(b'\0' + bytes(self.px[y * self.w * 3:(y + 1) * self.w * 3]) for y in range(self.h))
        chunk = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
        pathlib.Path(path).write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', self.w, self.h, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw, 6)) + chunk(b'IEND', b''))

COLORS = [(40, 50, 200), (210, 120, 20), (30, 150, 90), (150, 60, 160), (200, 40, 70), (20, 150, 170), (120, 120, 30), (90, 90, 90)]

def plot(path, series, title, flags_at):
    """series: [(label, [(t_ms, pos)], [(t_ms, speed)])]. Position on top, speed below; red ticks where flagged."""
    W, H, L, R = 1200, 820, 90, 20
    c = Canvas(W, H); c.text(L, 12, title, (20, 20, 20), 3)
    allt = [t for _, p, _ in series for t, _ in p] or [0, 1]
    t0, t1 = min(allt), max(allt) if max(allt) > min(allt) else min(allt) + 1
    panels = [('POSITION PX', 60, 400, [p for _, p, _ in series]), ('SPEED PX/S (SMOOTHED)', 450, 790, [s for _, _, s in series])]
    for name, top, bot, data in panels:
        vals = [v for d in data for _, v in d] or [0, 1]
        lo, hi = min(vals), max(vals)
        if name.startswith('SPEED'): lo, hi = min(lo, 0), max(hi, 0)
        if hi == lo: hi = lo + 1
        pad = (hi - lo) * 0.06; lo -= pad; hi += pad
        X = lambda t: L + (t - t0) / (t1 - t0) * (W - L - R)
        Y = (lambda v: top + (hi - v) / (hi - lo) * (bot - top))
        c.rect(L, top, W - R, bot, (255, 255, 255))
        for k in range(6):
            v = lo + (hi - lo) * k / 5; y = int(Y(v)); c.line(L, y, W - R, y, (230, 230, 230), 1); c.text(4, y - 5, f'{v:.0f}', (110, 110, 110))
        for k in range(11):
            t = t0 + (t1 - t0) * k / 10; x = int(X(t)); c.line(x, top, x, bot, (236, 236, 236), 1)
            if name.startswith('SPEED'): c.text(x - 12, bot + 8, f'{t:.0f}', (110, 110, 110))
        if lo < 0 < hi: c.line(L, int(Y(0)), W - R, int(Y(0)), (170, 170, 170), 1)
        for t in flags_at: x = int(X(t)); c.line(x, top, x, bot, (230, 70, 60), 1)
        c.text(L + 6, top + 6, name, (90, 90, 90))
        for k, d in enumerate(data):
            col = COLORS[k % len(COLORS)]
            for (ta, va), (tb, vb) in zip(d, d[1:]): c.line(X(ta), Y(va), X(tb), Y(vb), col, 2)
            for t, v in d: c.rect(X(t) - 2, Y(v) - 2, X(t) + 3, Y(v) + 3, col)
    c.text(W - R - 60, H - 20, 'T MS', (110, 110, 110))
    for k, (label, _, _) in enumerate(series):  # Legend, four to a line.
        x, y = L + 6 + 270 * (k % 4), 34 + 11 * (k // 4); c.rect(x, y + 2, x + 16, y + 8, COLORS[k % len(COLORS)]); c.text(x + 22, y, label, (40, 40, 40))
    c.save(path)

def contact_sheet(video, path, t_from, t_to, axis, at, cols=8, maxn=40):
    """Every frame in the motion window (up to maxn), with the probe line in red."""
    times = [t for t in frame_times(video) if t_from - 0.05 <= t <= t_to + 0.12]
    if not times: return
    step = max(1, math.ceil(len(times) / maxn)); n = len(times[::step]); rows = math.ceil(n / cols)
    line = f"drawbox=x={at-2}:y=0:w=5:h=ih:color=red@0.8:t=fill" if axis == 'x' else f"drawbox=x=0:y={at-2}:w=iw:h=5:color=red@0.8:t=fill"
    sel = f"select='between(t\\,{times[0]-0.001}\\,{times[-1]+0.001})*not(mod(n-{0}\\,1))'"
    vf = f"{sel},select='not(mod(n\\,{step}))',{line},scale=216:-2,tile={cols}x{rows}:padding=4:color=white"
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', str(video), '-fps_mode', 'passthrough', '-vf', vf, '-frames:v', '1', str(path)], check=True)

# ---------------------------------------------------------------- main

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('video', nargs='?', help='a recording to analyse (omit with --record or --trace-only)')
    ap.add_argument('--record', action='store_true', help='record your emulator (ANDROID_SERIAL) while running --do commands')
    ap.add_argument('--trace', action='store_true', help='also collect the debug build\'s StillMotion trace while recording')
    ap.add_argument('--trace-file', help='analyse a saved trace (NAME-trace.txt from an earlier run, or `adb logcat -v raw -s StillMotion:D` output)')
    ap.add_argument('--trace-only', action='store_true', help='no video: the trace and gfxinfo only')
    ap.add_argument('--do', action='append', default=[], help='a device shell command (repeatable): "input swipe …", "sleep 1", "input keyevent BACK"')
    ap.add_argument('--pkg', default='dev.still.launcher.debug')
    ap.add_argument('--slow', type=float, default=1, help='animation scale while recording; times are divided back')
    ap.add_argument('--probe', action='append', default=[], help='x=COLUMN or y=ROW (repeatable)')
    ap.add_argument('--from', dest='start', type=int, default=0, help='start scanning the probe line at this pixel')
    ap.add_argument('--brighter', type=int, help='edge = first pixel brighter than this (0-255 gray)')
    ap.add_argument('--darker', type=int, help='edge = first pixel darker than this')
    ap.add_argument('--last', action='store_true', help='scan from the far end instead')
    ap.add_argument('--window', help='only analyse START-END seconds of the video (e.g. 1.2-2.6), one motion at a time')
    ap.add_argument('--rest-ms', type=float, default=150, help='stillness that separates two motions')
    ap.add_argument('--gap-ms', type=float, default=20)
    ap.add_argument('--jitter', type=float, default=2, help='px of movement to ignore as noise')
    ap.add_argument('--only', help='keep only series whose label contains this (e.g. sheet_top)')
    ap.add_argument('--out', default='motion-check')
    ap.add_argument('--name', default='motion')
    a = ap.parse_args()
    outdir = pathlib.Path(a.out); outdir.mkdir(parents=True, exist_ok=True)
    report, gfx, trace = [], '', ''
    video = pathlib.Path(a.video) if a.video else None
    if a.record or a.trace_only:
        video, gfx, trace = record(a, outdir)
        if trace: (outdir / f'{a.name}-trace.txt').write_text(trace)
    if a.trace_file: trace = pathlib.Path(a.trace_file).read_text()
    scale = a.slow if (a.record or a.trace_only) else 1
    win = tuple(map(float, a.window.split('-'))) if a.window else None
    all_series = []  # (label, samples)
    if video and a.probe:
        if a.brighter is None and a.darker is None: sys.exit('Give --brighter or --darker for the probe.')
        times = frame_times(video)
        for p in a.probe:
            axis, at = p.split('='); at = int(at)
            lines, _ = probe_lines(video, axis, at)
            n = min(len(times), len(lines))
            samples = [(times[i], edge(lines[i], a.start, a.brighter, a.darker, a.last)) for i in range(n)]
            all_series.append((f'{axis}={at} edge', samples))
    for name, pts in sorted(parse_trace(trace).items()):
        all_series.append((f'trace {name}', pts))
    if a.only: all_series = [(l, s) for l, s in all_series if a.only in l]
    if win: all_series = [(l, [(t, v) for t, v in s if win[0] <= t <= win[1]]) for l, s in all_series]
    plotted, flag_times, csv_rows, first = [], [], [], None
    for label, samples in all_series:
        found = motions(samples, a.jitter, a.rest_ms, scale, split_gaps=label.startswith('trace'))
        if not found: report.append(f'== {label}: no motion found'); continue
        for k, w in enumerate(found, 1):
            s, sm, flags = analyse(w, a.gap_ms, a.jitter); t0 = s['start']; tag = f'{label} #{k}'
            if first is None: first = (w, label)
            report.append(f"== {tag} at {t0:.3f} s: {s['frames']} frames over {s['duration_ms']:.0f} ms, travel {s['travel']:+.0f} px, peak {s['peak']:.0f} px/s, {s['peaks']} speed peak(s), worst frame gap {s['worst_gap_ms']:.0f} ms")
            report.append('   positions: ' + ' '.join(f'{v:.0f}' for _, v in w))
            report += [f'   ! {f}' for f in flags] or ['   no flags: one continuous motion']
            plotted.append((tag, [((t - t0) * 1000, v) for t, v in w], [((t - t0) * 1000, v) for t, v in sm]))
            for f in flags:
                m = re.search(r'at (\d+) ms|before (\d+) ms', f)
                if m: flag_times.append(float(m.group(1) or m.group(2)))
            for (t, v), spd in zip(w, [None] + [x[1] for x in sm]): csv_rows.append((tag, f'{(t - t0) * 1000:.1f}', f'{v:.1f}', '' if spd is None else f'{spd:.0f}'))
    if gfx:
        report.append(f'== gfxinfo {a.pkg}'); report += ['   ' + l for l in gfx_summary(gfx)]
    if plotted:
        png = outdir / f'{a.name}.png'; plot(png, plotted, a.name, flag_times); report.append(f'plot: {png.resolve()}')
        with open(outdir / f'{a.name}.csv', 'w', newline='') as f: csv.writer(f).writerows([('series', 't_ms', 'pos_px', 'speed_px_s')] + csv_rows)
    if video and a.probe and first and first[1].endswith('edge'):
        w = first[0]; axis, at = a.probe[0].split('=')
        sheet = outdir / f'{a.name}-sheet.png'; contact_sheet(video, sheet, w[0][0] * scale, w[-1][0] * scale, axis, int(at)); report.append(f'contact sheet (first motion): {sheet.resolve()}')
    if video and a.record: report.append(f'video: {video.resolve()}')
    text = '\n'.join(report); print(text); (outdir / f'{a.name}.txt').write_text(text + '\n')

if __name__ == '__main__': main()
