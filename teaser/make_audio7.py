# -*- coding: utf-8 -*-
"""magnetic-launch 配乐：14s，48kHz 立体声，numpy 合成。
分段对应分镜：A 0-2.5 空白虚空 / B 2.5-6 磁贴浮现 / C 6-9 聚拢吸附 /
D 9-11.5 三次轻点 / E 11.5-12 戛然而止 / F 12-14 Logo 浮出收尾。
风格：极简、克制、神秘，音量整体压低。
"""
import os
import wave
import numpy as np

SR = 48000
DUR = 14.0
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


def air(start, dur, gain=0.05, lp=0.08):
    """哑光颗粒感的高频气声，极轻。"""
    n = int(dur * SR)
    noise = np.random.randn(n)
    out = np.zeros(n)
    acc = 0.0
    for i in range(n):
        acc += lp * (noise[i] - acc)
        out[i] = acc
    e = np.ones(n)
    a = int(0.4 * SR)
    r = int(0.5 * SR)
    e[:a] = np.linspace(0, 1, a)
    e[-r:] *= np.linspace(1, 0, r)
    add(out * e * gain, start)


def bell(freq, start, gain=0.16, dur=1.2):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    sig = (np.sin(2 * np.pi * freq * tt) + 0.3 * np.sin(2 * np.pi * freq * 2.01 * tt))
    sig *= np.exp(-tt * 3.2)
    add(sig * gain, start)


def tap(start, freq=1200.0, gain=0.09):
    """发光圆点的轻点：极短的柔和叮。"""
    add(note(freq, 0.07, gain=gain, attack=0.001, release=0.05), start)


def glide(f1, f2, start, dur, gain=0.05):
    """聚拢阶段的微弱上滑音。"""
    n = int(dur * SR)
    tt = np.arange(n) / SR
    f = f1 * np.exp(np.log(f2 / f1) * tt / tt[-1])
    phase = np.cumsum(2 * np.pi * f / SR)
    sig = np.sin(phase) * 0.6
    e = np.ones(n)
    e[: int(0.1 * SR)] = np.linspace(0, 1, int(0.1 * SR))
    e[-int(0.3 * SR):] *= np.linspace(1, 0, int(0.3 * SR))
    add(sig * e * gain, start)


def impact(start, gain=0.5):
    n = int(1.6 * SR)
    tt = np.arange(n) / SR
    sig = np.sin(2 * np.pi * 55 * tt) * np.exp(-tt * 2.2)
    sig += 0.4 * np.sin(2 * np.pi * 110 * tt) * np.exp(-tt * 3.0)
    add(sig * gain, start)


# ---- A 0-2.5 空白虚空：极低 drone + 轻微气声，神秘安静 ----
pad_chord([55.0, 110.0], 0.0, 2.6, gain=0.030)
air(0.0, 2.4, 0.032, lp=0.05)
add(note(220.0, 1.2, gain=0.030, attack=1.0, release=0.9), 0.4)

# ---- B 2.5-6 磁贴浮现：pad 渐入，稀疏细碎高音错峰点缀 ----
pad_chord([146.8, 220.0, 293.7], 2.5, 3.6, gain=0.048)
for i, st in enumerate([2.8, 3.35, 3.9, 4.45, 5.0, 5.55]):
    bell(880.0 + 40 * (i % 3), st, gain=0.045)
    tap(st + 0.18, 1760.0 + 60 * (i % 2), 0.030)

# ---- C 6-9 聚拢吸附：渐强上滑，磁吸落位柔和 impact ----
pad_chord([174.6, 220.0, 261.6], 6.0, 3.0, gain=0.060)
glide(220.0, 440.0, 6.1, 2.6, 0.05)
for i, st in enumerate([6.3, 6.9, 7.5, 8.1, 8.6]):
    tap(st, 1000.0 + 150 * i, 0.038)
impact(8.95, 0.30)

# ---- D 9-11.5 三次轻点：三声叮，逐次更轻更短 ----
pad_chord([196.0, 246.9, 293.7], 9.0, 2.55, gain=0.052)
tap(9.0, 1568.0, 0.075)
tap(10.0, 1318.5, 0.060)
tap(10.95, 1046.5, 0.050)
# 第三页更克制：音量整体微降
mix[int(10.9 * SR):int(11.5 * SR)] *= 0.85

# ---- E 11.5-12 戛然而止：静默 ----

# ---- F 12-14 Logo 浮出：轻柔尾声和弦，渐弱收尾 ----
pad_chord([220.0, 261.6, 329.6], 12.0, 2.0, gain=0.055)
bell(659.3, 12.0, gain=0.07)
bell(880.0, 12.5, gain=0.05)
add(note(440.0, 1.4, gain=0.045, attack=0.8, release=1.0), 12.9)

# 归一化到 -1..1，整体增益再压一点
mix = mix / (np.max(np.abs(mix)) + 1e-9)
mix *= 0.82

# 立体声：左右微差
rng = np.random.default_rng(7)
left = mix
right = mix * 0.985 + np.concatenate([mix[1:], [0]]) * 0.015

out = np.empty(N * 2, dtype=np.float32)
out[0::2] = left.astype(np.float32)
out[1::2] = right.astype(np.float32)
data = (out * 32767).astype(np.int16).tobytes()

path = os.path.join(HERE, "audio7.wav")
with wave.open(path, "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes(data)
print("written", path, len(data), "bytes")
