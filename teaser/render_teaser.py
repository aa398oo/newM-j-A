"""Mineport Android 超先行预告 — 1920x1080 / 30fps / 18s 逐帧渲染。

素材全部来自 android/shots 的真机截图；不依赖 PC 项目的任何资源。
用法：
    python render_teaser.py            # 渲染全部帧到 frames/
    python render_teaser.py --stills   # 只输出若干静帧到 stills/，用于校对构图
"""

from __future__ import annotations

import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1920, 1080
FPS = 30
DUR = 18.0
NFRAMES = int(round(DUR * FPS))

HERE = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.normpath(os.path.join(HERE, "..", "shots"))
FRAMES = os.path.join(HERE, "frames")
STILLS = os.path.join(HERE, "stills")

F_CN_B = "C:/Windows/Fonts/msyhbd.ttc"
F_CN = "C:/Windows/Fonts/msyh.ttc"
F_EN_B = "C:/Windows/Fonts/seguisb.ttf"
F_EN = "C:/Windows/Fonts/segoeui.ttf"

GREEN = (47, 224, 168)
GREEN_SOFT = (120, 233, 196)
WHITE = (238, 246, 242)
MUTED = (146, 170, 163)
DIM = (98, 118, 112)

_fonts: dict[tuple[str, int], ImageFont.FreeTypeFont] = {}


def font(path: str, size: int) -> ImageFont.FreeTypeFont:
    key = (path, size)
    if key not in _fonts:
        _fonts[key] = ImageFont.truetype(path, size, index=0)
    return _fonts[key]


def clamp(v: float, lo: float = 0.0, hi: float = 1.0) -> float:
    return max(lo, min(hi, v))


def lerp(a: float, b: float, t: float) -> float:
    return a + (b - a) * t


def ease_out(t: float) -> float:
    t = clamp(t)
    return 1 - (1 - t) ** 3


def ease_in_out(t: float) -> float:
    t = clamp(t)
    return 3 * t * t - 2 * t * t * t


# ---------------------------------------------------------------- 基础图层

def build_base() -> Image.Image:
    """深绿背景 + 细网格，整段复用。"""
    y = np.linspace(0.0, 1.0, H, dtype=np.float32)[:, None]
    top = np.array([14, 26, 23], dtype=np.float32)
    bot = np.array([7, 12, 11], dtype=np.float32)
    grad = top[None, :] * (1 - y) + bot[None, :] * y
    arr = np.repeat(grad[:, None, :], W, axis=1).astype(np.uint8)
    img = Image.fromarray(arr, "RGB").convert("RGBA")
    grid = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(grid)
    step = 96
    for x in range(0, W + step, step):
        d.line([(x, 0), (x, H)], fill=(255, 255, 255, 6), width=1)
    for yy in range(0, H + step, step):
        d.line([(0, yy), (W, yy)], fill=(255, 255, 255, 6), width=1)
    img.alpha_composite(grid)
    return img


def glow_layer(cx: float, cy: float, radius: float, alpha: float, color=GREEN) -> Image.Image:
    """径向柔光，小图生成后放大，避免逐帧高斯模糊。"""
    size = 160
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    dx = (xx - size / 2) / (size / 2)
    dy = (yy - size / 2) / (size / 2)
    dist = np.sqrt(dx * dx + dy * dy)
    falloff = np.clip(1 - dist, 0, 1) ** 2.2
    a = (falloff * alpha).astype(np.uint8)
    rgb = np.zeros((size, size, 4), dtype=np.uint8)
    rgb[..., 0], rgb[..., 1], rgb[..., 2] = color
    rgb[..., 3] = a
    small = Image.fromarray(rgb, "RGBA")
    big = radius * 2
    small = small.resize((big, big), Image.BICUBIC)
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    layer.paste(small, (int(cx - radius), int(cy - radius)), small)
    return layer


def cover_crop(img: Image.Image, w: int, h: int, scale: float, ox: float = 0.5, oy: float = 0.5) -> Image.Image:
    """等比铺满并居中裁切，scale 做 Ken Burns。"""
    r = max(w / img.width, h / img.height) * scale
    nw, nh = int(img.width * r + 0.5), int(img.height * r + 0.5)
    im = img.resize((nw, nh), Image.LANCZOS)
    left = int((nw - w) * ox)
    top = int((nh - h) * oy)
    return im.crop((left, top, left + w, top + h))


def rounded(img: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.width - 1, img.height - 1], radius=radius, fill=255)
    out = img.convert("RGBA")
    out.putalpha(mask)
    return out


def shadowed(card: Image.Image, blur: int = 28, alpha: int = 155) -> tuple[Image.Image, int]:
    pad = blur * 2
    sh = Image.new("RGBA", (card.width + pad * 2, card.height + pad * 2), (0, 0, 0, 0))
    sh.paste(card, (pad, pad), card)
    black = Image.new("RGBA", sh.size, (0, 0, 0, alpha))
    sh = Image.composite(black, sh, sh.split()[3])
    sh = sh.filter(ImageFilter.GaussianBlur(blur))
    base = Image.new("RGBA", sh.size, (0, 0, 0, 0))
    base.alpha_composite(sh)
    base.alpha_composite(card, (pad, pad))
    return base, pad


def text_spaced(d: ImageDraw.ImageDraw, xy: tuple[float, float], s: str, f: ImageFont.FreeTypeFont,
                fill, spacing: float, center: bool = False) -> None:
    total = sum(f.getlength(ch) for ch in s) + spacing * max(0, len(s) - 1)
    x, y = xy
    if center:
        x -= total / 2
    for ch in s:
        d.text((x, y), ch, font=f, fill=fill, anchor="lm")
        x += f.getlength(ch) + spacing


def shot(name: str) -> Image.Image:
    return Image.open(os.path.join(SHOTS, name)).convert("RGB")


def bottom_scrim(img: Image.Image, height: int, strength: int = 240) -> Image.Image:
    scrim = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(scrim)
    y0 = H - height
    for i in range(height):
        a = int(strength * (i / height) ** 1.5)
        d.line([(0, y0 + i), (W, y0 + i)], fill=(5, 9, 8, a))
    out = img.copy().convert("RGBA")
    out.alpha_composite(scrim)
    return out


def fade(img: Image.Image, lt: float, dur: float, edge: float = 0.32) -> Image.Image:
    a = min(1.0, lt / edge, max(0.0, (dur - lt)) / edge)
    if a >= 1.0:
        return img
    layer = Image.new("RGBA", img.size, (3, 6, 5, int(255 * (1 - a))))
    out = img.convert("RGBA")
    out.alpha_composite(layer)
    return out.convert("RGB")


# ---------------------------------------------------------------- 元素

def draw_logo(d: ImageDraw.ImageDraw, cx: float, cy: float, size: float, alpha: float = 1.0) -> None:
    """像素方块图标：绿色圆角底 + 白色 M。"""
    a = int(255 * clamp(alpha))
    if a <= 0:
        return
    s = size
    box = [cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2]
    d.rounded_rectangle(box, radius=int(s * 0.26), fill=(28, 187, 140, a))
    d.rounded_rectangle([cx - s * 0.5, cy - s * 0.5, cx + s * 0.5, cy - s * 0.06],
                        radius=int(s * 0.26), fill=(70, 226, 176, int(a * 0.5)))
    white = (245, 253, 249, a)
    lx, rx = cx - s * 0.235, cx + s * 0.235
    ty, by = cy - s * 0.255, cy + s * 0.255
    stroke = max(3, int(s * 0.105))
    d.line([(lx, by), (lx, ty), (cx, cy + s * 0.035), (rx, ty), (rx, by)],
           fill=white, width=stroke, joint="curve")


def pill(d: ImageDraw.ImageDraw, x: float, y: float, s: str, f: ImageFont.FreeTypeFont, alpha: float) -> float:
    pad_x, h = 22, 46
    tw = f.getlength(s)
    d.rounded_rectangle([x, y, x + tw + pad_x * 2, y + h], radius=h // 2,
                        outline=(52, 104, 90, int(220 * alpha)), width=2)
    d.text((x + pad_x, y + h / 2 + 1), s, font=f, fill=GREEN_SOFT + (int(235 * alpha),), anchor="lm")
    return tw + pad_x * 2


# ---------------------------------------------------------------- 场景

BASE = build_base()
_CARD_CACHE: dict[tuple[str, int], Image.Image] = {}


def _card_img(name: str, w: int) -> Image.Image:
    key = (name, w)
    if key not in _CARD_CACHE:
        im = shot(name)
        _CARD_CACHE[key] = rounded(im.resize((w, int(im.height * w / im.width)), Image.LANCZOS), 18)
    return _CARD_CACHE[key]


def scene_a(t: float, lt: float, dur: float) -> Image.Image:
    img = BASE.copy()
    pulse = 0.5 + 0.5 * math.sin(lt * 2.4)
    img.alpha_composite(glow_layer(W / 2, H / 2 - 40, 760, 46 + 16 * pulse))
    d = ImageDraw.Draw(img)

    k = ease_out(lt / 0.9)
    size = lerp(96, 132, k)
    draw_logo(d, W / 2, 392 - (1 - k) * 26, size, k)

    a1 = ease_out((lt - 0.55) / 0.7)
    d.text((W / 2, 566), "Mineport", font=font(F_EN_B, 96), fill=WHITE + (int(255 * a1),), anchor="mm")

    a2 = ease_out((lt - 0.9) / 0.7)
    d.text((W / 2, 650), "Minecraft Java 版 · Android 启动器",
           font=font(F_CN, 30), fill=MUTED + (int(255 * a2),), anchor="mm")

    a3 = ease_out((lt - 1.25) / 0.7)
    line_w = 54 * a3
    d.line([(W / 2 - 190 - line_w, 730), (W / 2 - 190, 730)], fill=GREEN + (int(180 * a3),), width=2)
    d.line([(W / 2 + 190, 730), (W / 2 + 190 + line_w, 730)], fill=GREEN + (int(180 * a3),), width=2)
    text_spaced(d, (W / 2, 730), "超 · 先行预告", font(F_CN_B, 30), GREEN + (int(255 * a3),), 10, center=True)

    a4 = ease_out((lt - 1.6) / 0.7)
    d.text((W / 2, 960), "TEASER  2026", font=font(F_EN, 20), fill=DIM + (int(255 * a4),), anchor="mm")
    return fade(img.convert("RGB"), lt, dur)


def _split_scene(lt: float, dur: float, name: str, kicker: str, line1: str, line2: str,
                 sub: str, tags: list[str], card_w: int = 1120) -> Image.Image:
    """左侧文案 + 右侧真机截图卡片。"""
    img = BASE.copy()
    img.alpha_composite(glow_layer(1280, 540, 780, 34))
    card = _card_img(name, card_w)
    shadow, pad = shadowed(card, 26, 150)

    a = ease_out((lt - 0.12) / 0.62)
    rise = (1 - a) * 44
    right = 1840
    mid = 552
    x = right - card.width
    y = mid - card.height // 2
    img.alpha_composite(shadow, (x - pad, int(y - pad + rise)))

    d = ImageDraw.Draw(img)
    d.rectangle([112, 300, 118, 354], fill=GREEN + (int(255 * a),))
    d.text((138, 320), kicker, font=font(F_CN_B, 24), fill=GREEN + (int(255 * a),), anchor="lm")

    a1 = ease_out((lt - 0.22) / 0.6)
    d.text((108, 414), line1, font=font(F_CN_B, 58), fill=WHITE + (int(255 * a1),), anchor="lm")
    a2 = ease_out((lt - 0.34) / 0.6)
    d.text((108, 494), line2, font=font(F_CN_B, 58), fill=GREEN_SOFT + (int(255 * a2),), anchor="lm")

    a3 = ease_out((lt - 0.52) / 0.6)
    d.text((112, 584), sub, font=font(F_CN, 26), fill=MUTED + (int(255 * a3),), anchor="lm")

    a4 = ease_out((lt - 0.72) / 0.6)
    px = 112.0
    for tag in tags:
        px += pill(d, px, 660, tag, font(F_CN, 22), a4) + 14

    a5 = ease_out((lt - 1.0) / 0.6)
    d.text((112, 806), "真机截图 · 2712×1220", font=font(F_CN, 19), fill=DIM + (int(220 * a5),), anchor="lm")
    return fade(img.convert("RGB"), lt, dur)


def scene_b(t: float, lt: float, dur: float) -> Image.Image:
    return _split_scene(lt, dur, "v17-world.png", "01 · 真机运行",
                        "这不是串流。", "是手机上的 Java 版。",
                        "Minecraft Java 1.20.1，跑在 Android 上。",
                        ["Java 17", "离线可玩", "触屏操作"])


def scene_c(t: float, lt: float, dur: float) -> Image.Image:
    return _split_scene(lt, dur, "real-look1.png", "02 · 真的能玩",
                        "进得去，", "也走得动。",
                        "原版世界、Demo 世界，加载完直接进。",
                        ["鼠标模拟", "轮盘 / 准星", "性能叠层"])


def scene_d(t: float, lt: float, dur: float) -> Image.Image:
    return _split_scene(lt, dur, "m2-picked.png", "03 · 一步装好",
                        "原版 + Fabric，", "选完点一下。",
                        "加载器、依赖、资源，自动补齐。",
                        ["Fabric", "Forge", "OptiFine"])


def scene_e(t: float, lt: float, dur: float) -> Image.Image:
    return _split_scene(lt, dur, "v11-15s.png", "04 · 一个启动器全收",
                        "Fabric · Forge · 原版", "各玩各的。",
                        "每个实例独立内存、独立模组、独立存档。",
                        ["多实例", "独立配置", "一键切换"])


def scene_f(t: float, lt: float, dur: float) -> Image.Image:
    img = BASE.copy()
    pulse = 0.5 + 0.5 * math.sin(lt * 3.0)
    img.alpha_composite(glow_layer(W / 2, 470, 700, 40 + 18 * pulse))
    d = ImageDraw.Draw(img)

    a0 = ease_out((lt - 0.1) / 0.7)
    draw_logo(d, W / 2, 372, 104, a0)

    a1 = ease_out((lt - 0.35) / 0.7)
    text_spaced(d, (W / 2, 512), "COMING SOON", font(F_EN_B, 74), WHITE + (int(255 * a1),), 14, center=True)

    a2 = ease_out((lt - 0.7) / 0.7)
    d.text((W / 2, 600), "Mineport · Android", font=font(F_CN, 28), fill=MUTED + (int(255 * a2),), anchor="mm")

    a3 = ease_out((lt - 1.05) / 0.7)
    d.rounded_rectangle([W / 2 - 300, 690, W / 2 + 300, 762], radius=36, outline=(46, 92, 80, int(255 * a3)), width=2)
    d.text((W / 2, 726), "github.com/aa398oo/newM-j-A", font=font(F_EN, 27),
           fill=GREEN + (int(255 * a3),), anchor="mm")

    a4 = ease_out((lt - 1.45) / 0.7)
    d.text((W / 2, 850), "开发中画面，不代表最终品质", font=font(F_CN, 22), fill=DIM + (int(255 * a4),), anchor="mm")
    return fade(img.convert("RGB"), lt, dur, edge=0.5)


SCENES = [
    (2.6, scene_a),
    (3.2, scene_b),
    (2.8, scene_c),
    (3.0, scene_d),
    (3.0, scene_e),
    (3.4, scene_f),
]
assert abs(sum(s[0] for s in SCENES) - DUR) < 1e-6, sum(s[0] for s in SCENES)


def frame_at(t: float) -> Image.Image:
    t = clamp(t, 0.0, DUR - 1e-6)
    acc = 0.0
    for dur, fn in SCENES:
        if t < acc + dur:
            return fn(t, t - acc, dur)
        acc += dur
    return SCENES[-1][1](t, t - acc, SCENES[-1][0])


def main() -> None:
    os.makedirs(FRAMES, exist_ok=True)
    os.makedirs(STILLS, exist_ok=True)
    if "--stills" in sys.argv:
        for t in (0.9, 2.2, 4.4, 7.4, 10.4, 13.4, 16.6):
            frame_at(t).save(os.path.join(STILLS, f"t{t:04.1f}.png"))
            print("still", t)
        return
    for i in range(NFRAMES):
        frame_at(i / FPS).convert("RGB").save(os.path.join(FRAMES, f"{i:04d}.jpg"), quality=92, subsampling=1)
    print("frames", NFRAMES)


if __name__ == "__main__":
    main()