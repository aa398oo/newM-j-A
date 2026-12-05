# -*- coding: utf-8 -*-
"""teaser4 配乐：27s，48kHz 立体声，numpy 合成。"""
import os
import numpy as np

SR = 48000
DUR = 27.0
N = int(SR * DUR)
HERE = os.path.dirname(os.path.abspath(__file__))

t = np.arange(N) / SR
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


def pad_chord(freqs, start, dur, gain=0.09):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    sig = np.zeros(n)
    for f in freqs:
        for det in (-0.004, 0.0, 0.004):
            sig += np.sin(2 * np.pi * f * (1 + det) * tt + np.random.rand() * 6.28)
    sig /= len(freqs) * 3
    e = np.ones(n)
    a = int(0.5 * SR)
    r = int(0.7 * SR)
    e[:a] = np.linspace(0, 1, a) ** 1.5
    e[-r:] *= np.linspace(1, 0, r) ** 1.2
    add(sig * e * gain, start)


def whoosh(start, dur=0.45, gain=0.25):
    n = int(dur * SR)
    noise = np.random.randn(n)
    # 简单一阶低通
    out = np.zeros(n)
    acc = 0.0
    for i in range(n):
        acc += 0.25 * (noise[i] - acc)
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


# 和弦：Am F C G Am F G C
chords = [
    ([220.0, 261.6, 329.6], 0.0, 3.4),
    ([174.6, 220.0, 261.6], 3.4, 3.4),
    ([196.0, 246.9, 329.6], 6.8, 3.4),
    ([196.0, 246.9, 293.7], 10.2, 3.4),
    ([220.0, 261.6, 329.6], 13.6, 3.4),
    ([174.6, 220.0, 261.6], 17.0, 3.4),
    ([196.0, 246.9, 293.7], 20.4, 3.4),
    ([261.6, 329.6, 392.0], 23.8, 3.2),
]
for freqs, st, du in chords:
    pad_chord(freqs, st, du + 0.4)

# 低音
for f, st, du in [(110, 0, 3.4), (87.3, 3.4, 3.4), (98, 6.8, 3.4), (98, 10.2, 3.4),
                  (110, 13.6, 3.4), (87.3, 17.0, 3.4), (98, 20.4, 3.4), (130.8, 23.8, 3.2)]:
    n = int(du * SR)
    tt = np.arange(n) / SR
    sig = np.sin(2 * np.pi * f * tt) * 0.55
    e = np.ones(n)
    e[: int(0.08 * SR)] = np.linspace(0, 1, int(0.08 * SR))
    e[-int(0.4 * SR):] *= np.linspace(1, 0, int(0.4 * SR))
    add(sig * e * 0.18, st)

# 片头撞音
impact(0.1, 0.45)
whoosh(2.8)
whoosh(7.8)
whoosh(12.8)
whoosh(17.8)
whoosh(22.8)

# 01 简洁：稀疏单音
for i, f in enumerate([440.0, 523.3, 659.3, 523.3, 440.0]):
    note(f, 0.5, gain=0.13, release=0.4, attack=0.005) if False else None
    add(note(f, 0.5, gain=0.14, release=0.4, attack=0.005), 3.6 + i * 0.8)
# 点击（按启动按钮）
add(note(880, 0.09, gain=0.12, attack=0.002, release=0.08), 5.45)

# 02 流畅：琶音
arp = [440.0, 523.3, 659.3, 880.0]
k = 0
x = 8.3
while x < 12.6:
    add(note(arp[k % 4], 0.16, gain=0.075, attack=0.003, release=0.12), x)
    k += 1
    x += 0.155

# 03 兼容：三音叠 + 切换声
for i in range(3):
    st = 13.9 + i * 1.4
    for f in (220.0, 277.2, 329.6):
        add(note(f, 0.7, gain=0.09, release=0.5), st)
    add(note(1320, 0.06, gain=0.06, attack=0.002, release=0.05), st)

# 04 个性：五个铃音
for i in range(5):
    bell(523.3 * (1.0 + 0.12 * i), 18.85 + i * 1.0, gain=0.15)

# 结尾
impact(22.95, 0.55)
add(note(880, 1.2, gain=0.10, attack=0.01, release=1.0), 23.2)
add(note(659.3, 1.6, gain=0.08, attack=0.02, release=1.4), 23.35)

# 母带：轻微饱和 + 归一
mix = np.tanh(mix * 1.25) * 0.9
peak = np.max(np.abs(mix)) or 1.0
mix = mix / peak * 0.82

# 立体声：右声道延迟 18ms
delay = int(0.018 * SR)
right = np.concatenate([np.zeros(delay), mix[:-delay]]) * 0.97
left = mix
stereo = np.stack([left, right * 0.55 + left * 0.45], axis=1)
stereo = np.clip(stereo, -1, 1)

# 16bit PCM WAV（不用 scipy）
import wave
path = os.path.join(HERE, "teaser4.wav")
with wave.open(path, "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes((stereo * 32767).astype("<i2").tobytes())
print("wrote", path, os.path.getsize(path))
