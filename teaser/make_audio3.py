# -*- coding: utf-8 -*-
"""Mineport 先行预告 II · 界面演示版的配乐：24s / 48kHz 立体声。

和 teaser2 的骨架一致（Am–F–C–G pad + 低音 + whoosh + 结尾 impact），
但场景切点换成界面演示版的 2.4 / 7.0 / 11.6 / 16.2 / 20.8，四个主题各给一种音色：
  01 简洁 —— 稀疏单音；
  02 流畅 —— 快速琶音（比 teaser2 更密，配合列表滚动）；
  03 兼容 —— 三音叠置；
  04 个性 —— 五个色点各一个上行铃音；
"""
import math
import os
import wave

import numpy as np

SR = 48000
DUR = 24.0
N = int(SR * DUR)
t = np.arange(N) / SR


def env_adsr(n, a=0.01, d=0.1, s=0.6, r=0.2):
    a_n = int(a * SR)
    d_n = int(d * SR)
    r_n = int(r * SR)
    x = np.ones(n)
    if a_n > 0:
        x[:a_n] = np.linspace(0, 1, a_n)
    if d_n > 0 and a_n + d_n < n:
        x[a_n:a_n + d_n] = np.linspace(1, s, d_n)
    if a_n + d_n < n:
        x[a_n + d_n:] = s
    if r_n > 0:
        x[-r_n:] *= np.linspace(1, 0, r_n)
    return x


def pad(freq, start, dur, gain=0.05, detune=0.004):
    i0 = int(start * SR)
    i1 = min(N, int((start + dur) * SR))
    n = i1 - i0
    if n <= 0:
        return np.zeros(0)
    tt = np.arange(n) / SR
    e = env_adsr(n, a=0.9, d=0.6, s=0.55, r=1.2)
    sig = (np.sin(2 * np.pi * freq * tt) +
           0.5 * np.sin(2 * np.pi * freq * (1 + detune) * tt) +
           0.35 * np.sin(2 * np.pi * freq * 0.5 * tt))
    return sig * e * gain


def tone(freq, start, dur, gain=0.05, kind="sine", decay=6.0):
    i0 = int(start * SR)
    i1 = min(N, int((start + dur) * SR))
    n = i1 - i0
    if n <= 0:
        return np.zeros(0)
    tt = np.arange(n) / SR
    e = np.exp(-decay * tt / max(dur, 1e-3))
    if kind == "bell":
        sig = (np.sin(2 * np.pi * freq * tt) +
               0.5 * np.sin(2 * np.pi * freq * 2.01 * tt) +
               0.22 * np.sin(2 * np.pi * freq * 3.02 * tt))
    elif kind == "pluck":
        sig = np.sin(2 * np.pi * freq * tt) + 0.3 * np.sin(2 * np.pi * freq * 2 * tt)
    else:
        sig = np.sin(2 * np.pi * freq * tt)
    return sig * e * gain


def whoosh(start, dur=0.6, gain=0.10):
    n = int(dur * SR)
    if n <= 0:
        return np.zeros(0)
    tt = np.arange(n) / SR
    noise = np.random.RandomState(int(start * 1000) % 999).randn(n)
    out = np.zeros(n)
    prev = 0.0
    for i in range(n):
        prev = prev * 0.82 + noise[i] * 0.18
        out[i] = prev
    e = np.sin(np.pi * tt / dur) ** 2
    return out * e * gain


def place(buf, sig, start):
    if len(sig) == 0:
        return
    i0 = int(start * SR)
    i1 = min(len(buf), i0 + len(sig))
    buf[i0:i1] += sig[:i1 - i0]


def main():
    left = np.zeros(N)
    right = np.zeros(N)

    def put(sig, start, pan=0.0):
        place(left, sig * (1 - max(0.0, pan)), start)
        place(right, sig * (1 + min(0.0, pan)), start)

    # 底：Am - F - C - G - Am - F，每段 4s，铺满 24s。
    chords = [(220.00, 261.63, 329.63), (174.61, 220.00, 261.63),
              (261.63, 329.63, 392.00), (196.00, 246.94, 293.66),
              (220.00, 261.63, 329.63), (174.61, 220.00, 261.63)]
    starts = [0.0, 4.0, 8.0, 12.0, 16.0, 20.0]
    for (f1, f2, f3), st in zip(chords, starts):
        for f, g in ((f1, 0.034), (f2, 0.025), (f3, 0.019)):
            put(pad(f, st, 4.6, g), st, pan=0.15)
        put(pad(f1 / 2, st, 4.6, 0.052), st)
        put(pad(f1, st, 4.6, 0.02, detune=0.006), st, pan=-0.2)

    # 转场 whoosh：五个切点，提前 0.12s 起。
    for st in (2.28, 6.88, 11.48, 16.08, 20.68):
        put(whoosh(st), st, pan=0.1)

    # 片头 0–2.4：一个低音撞 + 一点点微光。
    put(tone(110.0, 0.05, 2.2, 0.075, "sine", decay=2.2), 0.05)
    put(tone(880.0, 0.55, 1.6, 0.022, "bell", decay=2.8), 0.55, pan=0.2)

    # 01 简洁（2.4–7.0）：稀疏单音，D5 / A4 交替，1.05s 一下。
    notes = [587.33, 440.00, 587.33, 440.00]
    for k, f in enumerate(notes):
        st = 2.75 + k * 1.05
        put(tone(f, st, 1.5, 0.072, "sine", decay=3.0), st, pan=0.25 * (1 if k % 2 else -1))

    # 02 流畅（7.0–11.6）：五声音阶快速琶音，0.12s 一个，音量渐强。
    scale = [523.25, 587.33, 659.25, 783.99, 880.00, 783.99, 659.25, 587.33]
    st = 7.15
    k = 0
    while st < 11.1:
        f = scale[k % len(scale)]
        put(tone(f, st, 0.3, 0.028 + 0.013 * (k / 34.0), "pluck", decay=5.2), st,
            pan=0.3 * math.sin(k * 0.7))
        st += 0.12
        k += 1

    # 03 兼容（11.6–16.2）：三音同时叠，然后逐个单独重复。
    triad = (349.23, 440.00, 523.25)
    for i, f in enumerate(triad):
        put(tone(f, 11.85, 3.2, 0.048, "sine", decay=1.3), 11.85, pan=-0.3 + i * 0.3)
    for i, f in enumerate(triad):
        put(tone(f, 12.15 + i * 0.22, 1.1, 0.058, "bell", decay=3.6), 12.15 + i * 0.22,
            pan=-0.3 + i * 0.3)

    # 04 个性（16.2–20.8）：五个色点在 17.0 起依次弹入，各一个上行铃音。
    bells = [659.25, 783.99, 880.00, 1046.50, 1174.66]
    for i, f in enumerate(bells):
        st = 17.0 + i * 0.18
        put(tone(f, st, 1.7, 0.06, "bell", decay=2.9), st, pan=-0.4 + i * 0.2)

    # 收尾：20.8 impact + 长尾。
    put(tone(110.0, 20.78, 2.9, 0.12, "sine", decay=1.5), 20.78)
    put(tone(220.0, 20.78, 2.6, 0.058, "sine", decay=1.9), 20.78)
    put(tone(880.0, 21.0, 2.4, 0.03, "bell", decay=2.3), 21.0, pan=0.2)

    delay = int(0.018 * SR)
    right[delay:] += left[:-delay] * 0.22
    left[delay:] += right[:-delay] * 0.10

    peak = max(np.abs(left).max(), np.abs(right).max(), 1e-6)
    gain = 0.85 / peak
    left = np.tanh(left * gain * 1.1) * 0.92
    right = np.tanh(right * gain * 1.1) * 0.92

    stereo = np.stack([left, right], axis=1)
    pcm = (stereo * 32767).astype(np.int16)
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "teaser3.wav")
    with wave.open(out, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    print("wrote", out, pcm.nbytes)


if __name__ == "__main__":
    main()
