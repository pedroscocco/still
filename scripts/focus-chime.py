#!/usr/bin/env python3
"""Generates android/app/src/main/res/raw/focus_chime.ogg: two soft bell strikes (E5, then B5), the focus timer's end chime.
Needs ffmpeg with libopus. Run from the repo root: python3 scripts/focus-chime.py"""
import math, os, struct, subprocess, tempfile, wave

SR, DUR = 22050, 2.6
n = int(SR * DUR); out = [0.0] * n

def strike(t0, f, amp):
    for i in range(int(t0 * SR), n):
        t = i / SR - t0
        env = min(1, t / 0.006) * math.exp(-t * 2.4)
        v = math.sin(2 * math.pi * f * t) + 0.28 * math.sin(4 * math.pi * f * t) * math.exp(-t * 3) + 0.12 * math.sin(2 * math.pi * f * 2.76 * t) * math.exp(-t * 5)
        out[i] += amp * env * v

strike(0.0, 659.25, 0.30); strike(0.38, 987.77, 0.20)
fade = int(0.3 * SR)
for i in range(n - fade, n): out[i] *= (n - i) / fade
with tempfile.TemporaryDirectory() as d:
    wav = os.path.join(d, "chime.wav")
    with wave.open(wav, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, x)) * 32000)) for x in out))
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", wav, "-c:a", "libopus", "-b:a", "48k", "android/app/src/main/res/raw/focus_chime.ogg"], check=True)
