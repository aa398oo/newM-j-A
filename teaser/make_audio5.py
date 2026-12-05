# -*- coding: utf-8 -*-
"""passthrough 配乐：26s，48kHz 立体声，numpy 合成。
分段对应分镜：A 0-2.6 开场 / B 2.6-7 问题 / C 7-9 转折 / D1 9-11.8 直通 /
D2 11.9-14.8 深度 / D3 14.8-17.5 着色器 / E 17.5-22.5 结果 / F 22.5-26 收尾。
"""
import os
import wave
import numpy as np

SR = 48000
DUR = 26.0
N = int(SR * DUR)
HERE = os.path.dirname(os.path.abspath(__file__))

mix = np.zeros(N)


def env_ad(n, attack=0.01, release=0.3):
    a = int(attack * SR)
    r = int(release * SR)
    e = np.ones(n)
    if a > 0:
        e[:a] = np.linspace(0, 1, a)
    if r > 0:
        e[-r:] *= np.linspace(1, 0, r)
    return e


def add(sig, at, gain=1.0):
    i = int(at * SR)
    j = min(N, i + len(sig))
    if i < 0 or i >= N:
        return
    mix[i:j] += sig[: j - i] * gain


def note(freq, dur, gain=0.2, attack=0.01, release=0.25, detune=0.0):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    f = freq * (1 + detune)
    sig = np.sin(2 * np.pi * f * tt) + 0.35 * np.sin(2 * np.pi * f * 2 * tt) + 0.12 * np.sin(2 * np.pi * f * 3 * tt)
    return sig * env_ad(n, attack, release) * gain


def pad_chord(freqs, start, dur, gain=0.075):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    sig = np.zeros(n)
    for f in freqs:
        sig += np.sin(2 * np.pi * f * tt) * 0.5
        sig += np.sin(2 * np.pi * f * 1.003 * tt) * 0.5
    e = np.ones(n)
    a = int(0.5 * SR)
    r = int(0.6 * SR)
    e[:a] = np.linspace(0, 1, a)
    e[-r:] *= np.linspace(1, 0, r)
    add(sig * e * gain, start)


def whoosh(start, dur=0.45, gain=0.25, lp=0.25):
    n = int(dur * SR)
    noise = np.random.randn(n)
    out = np.zeros(n)
    acc = 0.0
    for i in range(n):
        acc += lp * (noise[i] - acc)
        out[i] = acc
    e = np.exp(-np.linspace(0, 6, n))
    e[: int(0.05 * SR)] *= np.linspace(0, 1, int(0.05 * SR))
    add(out * e * gain, start)


def bell(freq, start, gain=0.16, dur=1.2):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    sig = (np.sin(2 * np.pi * freq * tt) + 0.3 * np.sin(2 * np.pi * freq * 2.01 * tt))
    sig *= np.exp(-tt * 3.2)
    add(sig * gain, start)


def impact(start, gain=0.5):
    n = int(1.6 * SR)
    tt = np.arange(n) / SR
    sig = np.sin(2 * np.pi * 55 * tt) * np.exp(-tt * 2.2)
    sig += 0.4 * np.sin(2 * np.pi * 110 * tt) * np.exp(-tt * 3.0)
    add(sig * gain, start)


def click(start, gain=0.10, freq=1600.0):
    add(note(freq, 0.05, gain=gain, attack=0.001, release=0.04), start)


def bass_hit(start, freq=65.4, gain=0.30):
    n = int(0.5 * SR)
    tt = np.arange(n) / SR
    sig = np.sin(2 * np.pi * freq * tt) * np.exp(-tt * 7.0)
    add(sig * gain, start)


# ---- A 0-2.6 开场：低频垫 + 长扫 ----
pad_chord([110.0, 164.8, 220.0], 0.0, 2.8, gain=0.05)
impact(0.02, 0.42)
whoosh(0.0, 1.0, 0.26, lp=0.12)
add(note(880.0, 0.5, gain=0.05, attack=0.2, release=0.4), 0.9)

# ---- B 2.6-7.0 问题：机械 tick，越靠后越密 ----
pad_chord([146.8, 174.6, 220.0], 2.6, 4.5, gain=0.042)
x = 2.75
k = 0
while x < 6.9:
    accel = 1.0 - max(0.0, (x - 4.2) / 2.7) * 0.62
    click(x, 0.085, 1500.0 + 120 * (k % 3))
    x += 0.42 * accel
    k += 1
# 12 个方块穿过窄口：4.35-5.9 一串细密 tick
x = 4.35
while x < 5.95:
    click(x, 0.045, 2400.0)
    x += 0.075

# ---- C 7.0-9.0 转折：切开 ----
whoosh(6.95, 0.8, 0.34, lp=0.18)
impact(7.02, 0.55)
add(note(130.8, 0.9, gain=0.16, attack=0.005, release=0.7), 7.05)
pad_chord([261.6, 329.6, 392.0], 7.1, 1.9, gain=0.055)
whoosh(8.35, 0.55, 0.2, lp=0.3)

# ---- D1 9.0-11.8 直通：双轨同步脉冲 ----
pad_chord([174.6, 220.0, 261.6], 9.0, 2.9, gain=0.055)
for i in range(4):
    st = 9.25 + i * 0.62
    add(note(659.3, 0.22, gain=0.10, attack=0.004, release=0.2), st)
    add(note(987.8, 0.18, gain=0.055, attack=0.004, release=0.16), st + 0.01)
    bass_hit(st, 87.3, 0.16)

# ---- D2 11.9-14.8 深度：六层依次亮起 ----
pad_chord([196.0, 246.9, 293.7], 11.9, 2.9, gain=0.05)
for i in range(6):
    bell(523.3 * (1.0 + 0.055 * i), 11.95 + i * 0.24, gain=0.10)
    click(11.95 + i * 0.24, 0.03, 3200.0)

# ---- D3 14.8-17.5 着色器：六块地形落位 ----
pad_chord([220.0, 261.6, 329.6], 14.8, 2.7, gain=0.05)
for i in range(6):
    bass_hit(14.95 + i * 0.30, 73.4 + (i % 2) * 8.0, 0.22)
    click(14.95 + i * 0.30, 0.06, 900.0)
whoosh(14.7, 0.6, 0.18, lp=0.22)

# ---- E 17.5-22.5 结果：明亮 ----
pad_chord([261.6, 329.6, 392.0], 17.5, 5.0, gain=0.06)
arp = [523.3, 659.3, 784.0, 1046.5]
x = 17.9
k = 0
while x < 21.9:
    add(note(arp[k % 4], 0.18, gain=0.05, attack=0.003, release=0.15), x)
    k += 1
    x += 0.30
# 60 FPS 提示音
add(note(1318.5, 0.35, gain=0.07, attack=0.002, release=0.3), 18.05)
add(note(1760.0, 0.30, gain=0.05, attack=0.002, release=0.28), 18.28)

# ---- F 22.5-26 收尾 ----
impact(22.55, 0.5)
pad_chord([110.0, 164.8, 220.0, 329.6], 22.6, 3.4, gain=0.055)
add(note(880.0, 2.6, gain=0.06, attack=0.02, release=2.2), 22.8)
add(note(659.3, 2.8, gain=0.05, attack=0.02, release=2.4), 23.0)

# ---- 母带 ----
mix = np.tanh(mix * 1.2) * 0.9
peak = np.max(np.abs(mix)) or 1.0
mix = mix / peak * 0.80

delay = int(0.018 * SR)
right = np.concatenate([np.zeros(delay), mix[:-delay]]) * 0.97
stereo = np.stack([mix, right * 0.55 + mix * 0.45], axis=1)
stereo = np.clip(stereo, -1, 1)

path = os.path.join(HERE, "audio5.wav")
with wave.open(path, "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes((stereo * 32767).astype("<i2").tobytes())
print("wrote", path, os.path.getsize(path))
