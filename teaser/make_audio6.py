# -*- coding: utf-8 -*-
"""launcher-walkthrough 配乐：40s，48kHz 立体声，numpy 合成。
分段对应分镜：0-2.5 桌面点开启动器 / 2.5-7 首页选版本点启动 / 7-10 加载 /
10-16.8 游戏摇杆 / 16.8-18.8 回启动器点下载 / 18.8-23.7 下载页滚动进详情 /
23.7-29.5 详情页安装完成 / 29.5-33.3 个性化选蓝色 / 33.4-34.3 换色 /
34.7-36.4 回首页 / 36.4-40 outro LOGO 收尾。
"""
import os
import wave
import numpy as np

SR = 48000
DUR = 40.0
N = int(SR * DUR)
HERE = os.path.dirname(os.path.abspath(__file__))

mix = np.zeros(N)

def env_ad(n, attack=0.01, release=0.3):
    a = int(attack * SR); r = int(release * SR)
    e = np.ones(n)
    if a > 0: e[:a] = np.linspace(0, 1, a)
    if r > 0: e[-r:] *= np.linspace(1, 0, r)
    return e

def add(sig, at, gain=1.0):
    i = int(at * SR); j = min(N, i + len(sig))
    if i < 0 or i >= N: return
    mix[i:j] += sig[: j - i] * gain

def note(freq, dur, gain=0.2, attack=0.01, release=0.25, detune=0.0):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    f = freq * (1 + detune)
    sig = np.sin(2*np.pi*f*tt) + 0.35*np.sin(2*np.pi*f*2*tt) + 0.12*np.sin(2*np.pi*f*3*tt)
    return sig * env_ad(n, attack, release) * gain

def pad_chord(freqs, start, dur, gain=0.075):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    sig = np.zeros(n)
    for f in freqs:
        sig += np.sin(2*np.pi*f*tt) * 0.5
        sig += np.sin(2*np.pi*f*1.003*tt) * 0.5
    e = np.ones(n)
    a = int(0.5*SR); r = int(0.6*SR)
    e[:a] = np.linspace(0, 1, a); e[-r:] *= np.linspace(1, 0, r)
    add(sig * e * gain, start)

def whoosh(start, dur=0.45, gain=0.25, lp=0.25):
    n = int(dur * SR)
    noise = np.random.randn(n)
    out = np.zeros(n); acc = 0.0
    for i in range(n):
        acc += lp * (noise[i] - acc); out[i] = acc
    e = np.exp(-np.linspace(0, 6, n))
    e[: int(0.05*SR)] *= np.linspace(0, 1, int(0.05*SR))
    add(out * e * gain, start)

def bell(freq, start, gain=0.16, dur=1.2):
    n = int(dur * SR)
    tt = np.arange(n) / SR
    sig = (np.sin(2*np.pi*freq*tt) + 0.3*np.sin(2*np.pi*freq*2.01*tt)) * np.exp(-tt*3.2)
    add(sig * gain, start)

def impact(start, gain=0.5):
    n = int(1.6 * SR)
    tt = np.arange(n) / SR
    sig = np.sin(2*np.pi*55*tt) * np.exp(-tt*2.2)
    sig += 0.4*np.sin(2*np.pi*110*tt) * np.exp(-tt*3.0)
    add(sig * gain, start)

def click(start, gain=0.10, freq=1600.0):
    add(note(freq, 0.05, gain=gain, attack=0.001, release=0.04), start)

def bass_hit(start, freq=65.4, gain=0.30):
    n = int(0.5 * SR)
    tt = np.arange(n) / SR
    sig = np.sin(2*np.pi*freq*tt) * np.exp(-tt*7.0)
    add(sig * gain, start)

# 和弦（C 大调系，轻快）：C G Am F
C3 = [130.8, 261.6, 329.6]
G3 = [98.0, 196.0, 293.7]
A3 = [110.0, 220.0, 261.6]
F3 = [87.3, 174.6, 220.0]

# ---- 0-2.5 桌面点开启动器 ----
pad_chord(C3, 0.0, 2.6, gain=0.05)
whoosh(0.25, 0.5, 0.14, lp=0.15)
click(1.9, 0.12, 1400.0)          # 点 app 图标
impact(2.45, 0.30)                 # 启动器进入

# ---- 2.5-7.05 首页：选原版 + 点启动 ----
pad_chord(G3, 2.6, 4.4, gain=0.05)
click(4.4, 0.06, 900.0)            # 光标移到版本卡
click(5.2, 0.14, 1250.0)           # 选中原版
bass_hit(5.25, 98.0, 0.22)
click(6.0, 0.06, 900.0)
impact(6.68, 0.42)                 # 点「启动游戏」
whoosh(7.0, 0.5, 0.2, lp=0.2)

# ---- 7.05-10.15 加载：进度条 tick 加速 ----
pad_chord(A3, 7.1, 3.0, gain=0.045)
x = 7.45; k = 0
while x < 9.7:
    accel = 1.0 - max(0.0, (x - 7.6) / 2.1) * 0.55
    click(x, 0.06, 1500.0 + 100*(k % 3))
    x += 0.42 * accel; k += 1
whoosh(9.95, 0.5, 0.2, lp=0.25)

# ---- 10.15-16.8 游戏：轻快琶音 + 摇杆行走 ----
pad_chord(F3, 10.2, 6.6, gain=0.055)
arp = [523.3, 659.3, 784.0, 880.0]
x = 10.5; k = 0
while x < 15.0:
    add(note(arp[k % 4], 0.16, gain=0.045, attack=0.003, release=0.14), x)
    k += 1; x += 0.30
# 行走节奏（摇杆 11.2-14.8）：低频轻踏
x = 11.3
while x < 14.7:
    bass_hit(x, 87.3, 0.10)
    x += 0.62
click(15.9, 0.05, 900.0)           # 移到退出
click(16.6, 0.12, 1200.0)          # 点退出
whoosh(16.75, 0.4, 0.16, lp=0.25)

# ---- 16.8-18.8 回启动器点下载 ----
pad_chord(C3, 17.0, 2.0, gain=0.05)
click(18.5, 0.12, 1300.0)          # 点下载 rail
whoosh(18.75, 0.4, 0.15, lp=0.3)

# ---- 18.8-23.7 下载页：浏览 + 按住滚动 + 点进详情 ----
pad_chord(G3, 18.9, 4.8, gain=0.05)
x = 19.4; k = 0
while x < 21.0:
    add(note(arp[k % 4], 0.14, gain=0.035, attack=0.003, release=0.12), x)
    k += 1; x += 0.34
click(20.6, 0.05, 900.0)
whoosh(21.25, 1.0, 0.24, lp=0.14)  # 按住滚动
click(23.0, 0.05, 900.0)
click(23.6, 0.14, 1250.0)          # 点进详情
impact(23.68, 0.28)

# ---- 23.7-29.5 详情页：安装进度 + 完成 ----
pad_chord(A3, 23.8, 5.6, gain=0.05)
click(25.4, 0.05, 900.0)
click(26.1, 0.14, 1250.0)          # 点安装
bass_hit(26.15, 98.0, 0.2)
x = 26.4; k = 0
while x < 28.0:
    accel = 1.0 - max(0.0, (x - 26.5) / 1.5) * 0.5
    click(x, 0.055, 1500.0 + 100*(k % 3))
    x += 0.34 * accel; k += 1
bell(1318.5, 28.2, gain=0.16)      # 「已安装 ✓」完成音
click(28.9, 0.05, 900.0)
click(29.5, 0.1, 1100.0)           # 返回
whoosh(29.6, 0.35, 0.14, lp=0.3)

# ---- 29.5-33.3 个性化：选蓝色 ----
pad_chord(F3, 30.0, 3.4, gain=0.05)
click(30.3, 0.05, 900.0)
click(31.0, 0.12, 1300.0)          # 点个性化 rail
whoosh(31.25, 0.35, 0.14, lp=0.3)
click(32.6, 0.05, 900.0)
click(33.3, 0.14, 1250.0)          # 点蓝色 sw
add(note(659.3, 0.3, gain=0.08, attack=0.003, release=0.25), 33.35)

# ---- 33.4-34.3 换色：音高 sweep（绿→蓝 = 上滑） ----
n = int(0.9 * SR)
tt = np.arange(n) / SR
f = 392.0 * (1.0 + tt / 0.9 * 0.28)   # 392 → 502Hz
phase = 2 * np.pi * np.cumsum(f) / SR
sig = np.sin(phase) * 0.5 + np.sin(phase*2) * 0.12
sig *= env_ad(n, attack=0.08, release=0.25)
add(sig * 0.10, 33.4)
bell(1046.5, 34.32, gain=0.10)     # 完成提示

# ---- 34.7-36.4 回首页 ----
pad_chord(C3, 34.7, 1.8, gain=0.05)
click(34.7, 0.05, 900.0)
click(35.4, 0.12, 1300.0)          # 点回首页
whoosh(35.7, 0.35, 0.14, lp=0.3)

# ---- 36.4-40 outro LOGO ----
pad_chord([130.8, 261.6, 329.6, 392.0], 36.5, 3.5, gain=0.055)
whoosh(36.9, 0.5, 0.2, lp=0.2)
impact(37.02, 0.4)
bell(523.3, 37.2, gain=0.14)       # LOGO back.out
bell(659.3, 37.6, gain=0.13)       # 名字
bell(880.0, 38.1, gain=0.12)       # tag
bell(1046.5, 38.6, gain=0.11)      # note
add(note(659.3, 2.2, gain=0.05, attack=0.02, release=2.0), 38.8)

# ---- 母带 ----
mix = np.tanh(mix * 1.2) * 0.9
peak = np.max(np.abs(mix)) or 1.0
mix = mix / peak * 0.80

delay = int(0.018 * SR)
right = np.concatenate([np.zeros(delay), mix[:-delay]]) * 0.97
stereo = np.stack([mix, right * 0.55 + mix * 0.45], axis=1)
stereo = np.clip(stereo, -1, 1)

path = os.path.join(HERE, "audio6.wav")
with wave.open(path, "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes((stereo * 32767).astype("<i2").tobytes())
print("wrote", path, os.path.getsize(path))
