#!/usr/bin/env python3
"""Generates kaching.wav, the cash-register sound played when a shift is saved (standard library only).

Run from the repository root:  python3 tools/make_kaching.py

"ka": two short mechanical clicks (filtered noise) with a low thump, like a drawer latch.
"ching": two bell strikes built from inharmonic partials with slight detune (a shimmer),
then a few faint coin glints. Mono 16-bit PCM at 22.05 kHz, about 0.8 s.
"""
import math
import os
import random
import struct
import wave

RATE = 22050
LENGTH = 0.80
PEAK = 0.6
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw", "kaching.wav")

rng = random.Random(7)
n = int(RATE * LENGTH)
buf = [0.0] * n


def add_click(start, gain):
    s = int(start * RATE)
    prev = 0.0
    for i in range(int(0.012 * RATE)):
        if s + i >= n:
            break
        noise = rng.uniform(-1, 1)
        hp = noise - prev  # brighten: first difference
        prev = noise
        buf[s + i] += gain * hp * math.exp(-i / (0.0025 * RATE))


def add_thump(start, freq, gain):
    s = int(start * RATE)
    for i in range(int(0.05 * RATE)):
        t = i / RATE
        buf[s + i] += gain * math.sin(2 * math.pi * freq * t) * math.exp(-t / 0.012)


def add_bell(start, f0, gain):
    partials = [(1.0, 1.0, 0.55), (1.5, 0.55, 0.40), (2.0, 0.45, 0.32), (2.76, 0.30, 0.22), (3.4, 0.20, 0.16), (4.1, 0.12, 0.10)]
    s = int(start * RATE)
    attack = int(0.003 * RATE)
    for i in range(n - s):
        t = i / RATE
        a = min(1.0, i / attack)
        v = 0.0
        for ratio, amp, decay in partials:
            f = f0 * ratio
            if f > RATE / 2 - 500:
                continue
            env = math.exp(-t / decay)
            v += amp * env * 0.5 * (math.sin(2 * math.pi * f * t) + math.sin(2 * math.pi * (f + 3.5) * t))
        buf[s + i] += gain * a * v


def add_glint(start, freq, gain):
    s = int(start * RATE)
    for i in range(int(0.06 * RATE)):
        if s + i >= n:
            break
        t = i / RATE
        buf[s + i] += gain * math.sin(2 * math.pi * freq * t) * math.exp(-t / 0.015) * min(1.0, i / 20)


add_click(0.000, 0.9)
add_thump(0.000, 170, 0.5)
add_click(0.038, 0.7)
add_bell(0.075, 1975.0, 1.0)
add_bell(0.150, 2637.0, 0.55)
for start, freq, gain in [(0.24, 5200, 0.10), (0.31, 6100, 0.08), (0.37, 4700, 0.07), (0.45, 5600, 0.05)]:
    add_glint(start, freq, gain)

# Fade out the last 60 ms so the file ends on silence.
fade = int(0.06 * RATE)
for i in range(fade):
    buf[n - 1 - i] *= i / fade
top = max(abs(v) for v in buf) or 1.0
scale = PEAK / top
with wave.open(OUT, "wb") as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(RATE)
    w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, v * scale)) * 32767)) for v in buf))
print(OUT, os.path.getsize(OUT))
