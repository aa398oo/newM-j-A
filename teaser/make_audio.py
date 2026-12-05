"""为 18 秒预告片生成氛围音轨（48kHz 立体声，输出 teaser.wav）。"""

from __future__ import annotations

import math
import os
import wave

import numpy as np

SR = 48000
DUR = 18.0
N = int(SR * DUR)
HERE = os.path.dirname(os.path.abspath(__file__))

t = np.arange(N) / SR
rng = np.random.default_rng(11)


def env_ar(start: float, length: float, attack: float = 0.6, release: float = 1.4) -> np.ndarray:
    e = np.zeros(N)
    a0, a1 = max(0, int(start * SR)), min(N, int((start + length) * SR))
    seg = np.arange(a1 - a0) / SR
    e[a0:a1] = np.clip(seg / attack, 0, 1) * np.clip((length - seg) / release, 0, 1)
    return e


def pad(freqs: list[float], start: float, length: float, amp: float = 0.14) -> np.ndarray:
    e = env_ar(start, length, 1.0, 1.7)
    out = np.zeros(N)
    for f in freqs:
        for det in (-0.0015, 0.0, 0.0015):
            out += np.sin(2 * np.pi * f * (1 + det) * t + rng.random() * 0.4)
    out /= len(freqs) * 3
    return out * e * amp


# 和弦：每 3 秒换一次，落在场景边界附近
chords = [
    ([110.00, 130.81, 164.81], 0.0, 3.4),    # Am
    ([87.31, 130.81, 174.61], 2.9, 3.4),     # F
    ([130.81, 164.81, 196.00], 5.9, 3.2),    # C
    ([98.00, 123.47, 146.83], 8.7, 3.2),     # G
    ([110.00, 130.81, 164.81], 11.7, 3.2),   # Am
    ([87.31, 130.81, 174.61], 14.7, 3.3),    # F
]

audio = np.zeros(N)
for freqs, start, length in chords:
    audio += pad(freqs, start, length, 0.15)

# 55Hz 长低音
audio += 0.11 * np.sin(2 * np.pi * 55 * t) * np.clip(t / 2.0, 0, 1) * np.clip((DUR - t) / 2.0, 0, 1)

# 场景切换 whoosh
noise = rng.standard_normal(N)
lp = np.copy(noise)
for _ in range(3):
    lp = 0.5 * lp + 0.5 * np.roll(lp, 1)
for cut in (2.55, 5.75, 8.55, 11.55, 14.55):
    e = env_ar(cut - 0.32, 0.85, 0.45, 0.4)
    audio += 0.055 * lp * e

# 低频 impact：片头与结尾
for hit in (0.55, 14.62):
    e = np.exp(-np.clip(t - hit, 0, None) * 3.0) * (t >= hit)
    audio += 0.24 * np.sin(2 * np.pi * 48 * np.clip(t - hit, 0, None)) * e

# 高频微光
audio += 0.012 * np.sin(2 * np.pi * 880 * t) * np.clip(t / 3, 0, 1) * np.clip((DUR - t) / 3, 0, 1)

# 结尾渐弱
tail = np.clip((DUR - t) / 1.6, 0, 1)
audio *= tail

# 空间感
delay = int(0.18 * SR)
audio = audio + 0.22 * np.roll(audio, delay)
audio = audio / max(1e-6, np.abs(audio).max()) * 0.74

stereo = np.stack([audio, np.roll(audio, int(0.006 * SR))], axis=1)
pcm = (np.clip(stereo, -1, 1) * 32767).astype("<i2")
with wave.open(os.path.join(HERE, "teaser.wav"), "wb") as wf:
    wf.setnchannels(2)
    wf.setsampwidth(2)
    wf.setframerate(SR)
    wf.writeframes(pcm.tobytes())
print("audio ok", DUR)
