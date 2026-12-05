# -*- coding: utf-8 -*-
"""Mineport 先行预告 II · 界面演示版：四个主题配真实界面。

和纯抽象那支不同：这一支每一段都把真机截图当作主体（大卡片），文字退成标题与字幕，
再用轻微的推近/平移/缩放做「界面演示」的镜头感。仍然不出现游戏内画面。

1920x1080 / 30fps / 24s，Pillow 逐帧。

跑法：
    python render_teaser3.py            # 渲染全部帧到 frames3/
    python render_teaser3.py --stills   # 只出关键帧到 stills3/
    python render_teaser3.py --from 0 --to 240
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1920, 1080
FPS = 30
DUR = 24.0
FRAMES = int(DUR * FPS)

HERE = os.path.dirname(os.path.abspath(__file__))
SHOT_DIR = os.path.join(os.path.dirname(HERE), "shots")
FRAME_DIR = os.path.join(HERE, "frames3")
STILL_DIR = os.path.join(HERE, "stills3")

FONT_CN = r"C:\Windows\Fonts\msyh.ttc"
FONT_CNB = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_EN = r"C:\Windows\Fonts\seguisb.ttf"
FONT_ENB = r"C:\Windows\Fonts\segoeuib.ttf"

BG_TOP = (12, 20, 18)
BG_BOT = (6, 10, 9)
INK = (240, 246, 245)
INK_DIM = (148, 166, 163)
GREEN = (34, 211, 166)

# 截图原始尺寸固定 2712x1220（横屏真机）
SHOT_W, SHOT_H = 2712, 1220
CARD_X, CARD_Y = 160, 118
CARD_W, CARD_H = 1600, 720
CARD_R = 24

FONT_CACHE = {}
SHOT_CACHE = {}


def font(path, size):
    key = (path, size)
    if key not in FONT_CACHE:
        FONT_CACHE[key] = ImageFont.truetype(path, size)
    return FONT_CACHE[key]


def shot(name):
    if name not in SHOT_CACHE:
        SHOT_CACHE[name] = Image.open(os.path.join(SHOT_DIR, name)).convert("RGB")
    return SHOT_CACHE[name]


def clamp(v, lo=0.0, hi=1.0):
    return lo if v < lo else (hi if v > hi else v)


def lerp(a, b, t):
    return a + (b - a) * t


def ease_out_cubic(t):
    t = clamp(t)
    return 1.0 - (1.0 - t) ** 3


def ease_in_out_cubic(t):
    t = clamp(t)
    return 4 * t * t * t if t < 0.5 else 1 - (-2 * t + 2) ** 3 / 2


def ease_out_expo(t):
    t = clamp(t)
    return 1.0 if t >= 1 else 1 - 2 ** (-10 * t)


def spring(t):
    t = clamp(t)
    return 1 - math.exp(-6.2 * t) * math.cos(11.0 * t)


def lerp_color(a, b, t):
    t = clamp(t)
    return tuple(int(lerp(a[i], b[i], t)) for i in range(3))


def text(d, xy, s, f, fill, anchor="la", spacing=0):
    if spacing <= 0:
        d.text(xy, s, font=f, fill=fill, anchor=anchor)
        return
    widths = [d.textlength(ch, font=f) for ch in s]
    total = sum(widths) + spacing * (len(s) - 1)
    x = xy[0]
    if anchor[0] == "m":
        x -= total / 2
    elif anchor[0] == "r":
        x -= total
    for ch, w in zip(s, widths):
        d.text((x, xy[1]), ch, font=f, fill=fill, anchor="l" + anchor[1])
        x += w + spacing


def base_image():
    img = Image.new("RGB", (W, H), BG_BOT)
    d = ImageDraw.Draw(img)
    for y in range(H):
        d.line([(0, y), (W, y)], fill=lerp_color(BG_TOP, BG_BOT, y / (H - 1)))
    grid = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grid)
    step = 96
    for x in range(0, W + step, step):
        gd.line([(x, 0), (x, H)], fill=(120, 200, 180, 6))
    for y in range(0, H + step, step):
        gd.line([(0, y), (W, y)], fill=(120, 200, 180, 6))
    return Image.alpha_composite(img.convert("RGBA"), grid).convert("RGB")


def glow(img, cx, cy, radius, color, alpha):
    if alpha <= 0:
        return img
    size = 220
    g = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = g.load()
    for y in range(size):
        for x in range(size):
            dx = (x - size / 2) / (size / 2)
            dy = (y - size / 2) / (size / 2)
            r = math.sqrt(dx * dx + dy * dy)
            if r < 1:
                px[x, y] = (color[0], color[1], color[2], int(alpha * (1 - r) ** 2.2 * 255))
    g = g.resize((radius * 2, radius * 2), Image.BILINEAR)
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    layer.paste(g, (int(cx - radius), int(cy - radius)), g)
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def draw_logo(img, cx, cy, s, alpha=255):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.rounded_rectangle([cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2], radius=s * 0.24,
                        fill=(GREEN[0], GREEN[1], GREEN[2], alpha))
    lx, ty, by = cx - s * 0.22, cy - s * 0.20, cy + s * 0.22
    rx = cx + s * 0.22
    d.line([(lx, by), (lx, ty), (cx, cy + s * 0.035), (rx, ty), (rx, by)],
           fill=(255, 255, 255, alpha), width=max(3, int(s * 0.105)), joint="curve")
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def fade(img, lt, dur, edge_in=0.32, edge_out=0.32):
    a = 1.0
    if lt < edge_in:
        a = min(a, lt / edge_in)
    if lt > dur - edge_out:
        a = min(a, (dur - lt) / edge_out)
    a = clamp(a)
    if a >= 0.999:
        return img
    return Image.blend(Image.new("RGB", img.size, (0, 0, 0)), img, a)


def crop_zoom(img, zoom, center):
    w, h = img.size
    z = max(1.0, zoom)
    cw, ch = w / z, h / z
    cx, cy = center
    x0 = clamp(cx - cw / 2, 0, w - cw)
    y0 = clamp(cy - ch / 2, 0, h - ch)
    return img.crop((int(x0), int(y0), int(x0 + cw), int(y0 + ch))).resize((CARD_W, CARD_H), Image.LANCZOS)


BEZEL = 14


def paste_card(img, src, alpha=1.0, radius=CARD_R, box=None, bezel=True):
    """把一张（已裁好、已 resize 到卡片尺寸的）图贴到卡片位置。

    带阴影、圆角、描边；bezel=True 时外面再套一圈深色设备边框，
    让它看起来是「一块屏幕」而不是一张截图（借 clapper 的 device mockup 手法）。
    """
    x0, y0 = (CARD_X, CARD_Y) if box is None else box[:2]
    w, h = (CARD_W, CARD_H) if box is None else (box[2] - box[0], box[3] - box[1])
    pad = BEZEL if bezel else 0
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], radius=radius, fill=255)

    sh = Image.new("L", (w + 120, h + 120), 0)
    ImageDraw.Draw(sh).rounded_rectangle([60, 60, 60 + w, 60 + h], radius=radius + pad, fill=150)
    sh = sh.filter(ImageFilter.GaussianBlur(28))
    img.paste((0, 0, 0), (x0 - 60, y0 - 48), sh)

    if bezel:
        d0 = ImageDraw.Draw(img)
        d0.rounded_rectangle([x0 - pad + 1, y0 - pad + 1, x0 + w + pad - 1, y0 + h + pad - 1],
                             radius=radius + pad, fill=(25, 31, 30))
        d0.rounded_rectangle([x0 - pad + 1, y0 - pad + 1, x0 + w + pad - 1, y0 + h + pad - 1],
                             radius=radius + pad, outline=(255, 255, 255, 22), width=1)
        cx, ty = x0 + w / 2, y0 - pad + 5
        d0.ellipse([cx - 4, ty - 2, cx + 4, ty + 2], fill=(12, 16, 15))

    if alpha < 0.999:
        layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        layer.paste(src, (0, 0))
        layer.putalpha(mask.point(lambda v: int(v * alpha)))
        img.paste(layer, (x0, y0), layer)
    else:
        img.paste(src, (x0, y0), mask)

    d = ImageDraw.Draw(img)
    d.rounded_rectangle([x0, y0, x0 + w - 1, y0 + h - 1], radius=radius,
                        outline=(255, 255, 255, int(22 * alpha)), width=1)
    return img


def draw_kicker(d, s, fill, alpha):
    text(d, (CARD_X, 64), s, font(FONT_CN, 17), (fill[0], fill[1], fill[2], int(250 * alpha)), "la", 6)


def draw_caption(img, lt, title, sub, alpha=1.0):
    d = ImageDraw.Draw(img)
    p = ease_out_cubic((lt - 0.42) / 0.6) * alpha
    if p <= 0:
        return img
    dy = int((1 - p) * 14)
    text(d, (CARD_X, 882 + dy), title, font(FONT_CNB, 46), (255, 255, 255, int(255 * p)), "la")
    text(d, (CARD_X + 2, 952 + dy), sub, font(FONT_CN, 26), (162, 180, 177, int(240 * p)), "la")
    text(d, (CARD_X + CARD_W, 1030), "Mineport · Android", font(FONT_EN, 18),
         (110, 128, 125, int(200 * p)), "ra", 3)
    return img


def draw_finger(img, x, y, p):
    if p <= 0:
        return img
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    r = 26
    d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255, int(205 * p)))
    d.ellipse([x - r - 10, y - r - 10, x + r + 10, y + r + 10], outline=(255, 255, 255, int(70 * p)), width=2)
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def draw_pulse(img, x, y, p):
    if p <= 0 or p >= 1:
        return img
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    r = 30 + 110 * p
    d.ellipse([x - r, y - r, x + r, y + r], outline=(34, 211, 166, int(170 * (1 - p))), width=3)
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def card_point(sx, sy, zoom=1.0, center=(SHOT_W / 2, SHOT_H / 2)):
    """截图坐标 → 屏幕坐标（含缩放）。"""
    z = max(1.0, zoom)
    cw, ch = SHOT_W / z, SHOT_H / z
    cx, cy = center
    x0 = clamp(cx - cw / 2, 0, SHOT_W - cw)
    y0 = clamp(cy - ch / 2, 0, SHOT_H - ch)
    return (CARD_X + (sx - x0) / cw * CARD_W, CARD_Y + (sy - y0) / ch * CARD_H)


def scene_intro(lt, dur):
    img = base_image()
    img = glow(img, W / 2, H / 2 - 30, 470, GREEN, 0.10 * ease_out_cubic(lt / 0.8))
    k = ease_out_expo(lt / 0.7)
    s = int(lerp(66, 108, spring(lt / 0.9)))
    img = draw_logo(img, W / 2, H / 2 - 168, s, int(255 * k))
    d = ImageDraw.Draw(img)
    a = ease_out_cubic((lt - 0.3) / 0.6)
    if a > 0:
        text(d, (W / 2, H / 2 - 34), "Mineport", font(FONT_ENB, 86), (255, 255, 255, int(255 * a)), "mt")
        text(d, (W / 2, H / 2 + 70), "Minecraft Java 版 · Android 启动器", font(FONT_CN, 28),
             (176, 194, 190, int(255 * a)), "mt")
    b = ease_out_cubic((lt - 0.85) / 0.8)
    if b > 0:
        text(d, (W / 2, H / 2 + 186), "超 · 先行预告 II", font(FONT_CNB, 30),
             (GREEN[0], GREEN[1], GREEN[2], int(255 * b)), "mt", 6)
        text(d, (W / 2, H / 2 + 252), "界面演示 · 简洁 / 流畅 / 兼容 / 个性", font(FONT_CN, 23),
             (120, 140, 136, int(205 * b)), "mt", 2)
    return img


def ui_scene(lt, dur, shot_name, kicker, title, sub, zoom_at, center_at, fingers=None):
    img = base_image()
    src = shot(shot_name)
    enter = ease_out_cubic(lt / 0.55)
    zoom, center = zoom_at(lt)
    frame = crop_zoom(src, zoom, center)
    # 进入时整卡上浮 + 淡入
    y = CARD_Y + int((1 - enter) * 42)
    img = paste_card(img, frame, alpha=clamp(enter * 1.15), box=(CARD_X, y, CARD_X + CARD_W, y + CARD_H))
    d = ImageDraw.Draw(img)
    draw_kicker(d, kicker, GREEN, ease_out_cubic(lt / 0.45))
    if fingers:
        for (sx, sy, t0, tp) in fingers:
            fp = clamp((lt - t0) / 0.25)
            if fp > 0:
                px, py = card_point(sx, sy, zoom, center)
                img = draw_finger(img, px, py, fp)
                img = draw_pulse(img, px, py, (lt - tp) / 0.7)
                d = ImageDraw.Draw(img)
    img = draw_caption(img, lt, title, sub)
    return fade(img, lt, dur)


def scene_minimal(lt, dur):
    return ui_scene(
        lt, dur, "ui-home.png", "真实界面 · 简洁",
        "一屏，就是全部",
        "选版本、装模组、点启动——没有第二层菜单。",
        lambda t: (1.0 + 0.05 * ease_in_out_cubic(t / dur), (1356, 642)),
        None,
        fingers=[(790, 742, 1.35, 2.05)],
    )


def scene_fluid(lt, dur):
    # 视口中心下移 = 列表向上滚；再带一点推近，像手指正在滑。
    return ui_scene(
        lt, dur, "ui-mods.png", "真实界面 · 流畅",
        "滑到哪，跟到哪",
        "列表上滑，标题与分类自动让位；回顶自动展开。",
        lambda t: (1.03 + 0.05 * ease_in_out_cubic(t / dur),
                   (1356, 660 + 46 * ease_in_out_cubic((t - 0.5) / (dur - 1.2)))),
        None,
    )


def scene_compat(lt, dur):
    p = ease_in_out_cubic((lt - 0.55) / 2.3)
    return ui_scene(
        lt, dur, "ui-home.png", "真实界面 · 兼容",
        "Fabric · Forge · 原版",
        "每个版本独立一份存档，切换只是点一下。",
        lambda t: (1.0 + 0.32 * p, (1356 + 700 * p, 642 + 60 * p)),
        None,
    )


def scene_personal(lt, dur):
    img = base_image()
    src = shot("personalize2.png")
    enter = ease_out_cubic(lt / 0.55)
    zoom = 1.04
    frame = crop_zoom(src, zoom, (1356, 642))
    img = paste_card(img, frame, alpha=clamp(enter * 1.15),
                     box=(CARD_X, CARD_Y + int((1 - enter) * 42), CARD_X + CARD_W, CARD_Y + int((1 - enter) * 42) + CARD_H))
    d = ImageDraw.Draw(img)
    draw_kicker(d, "真实界面 · 个性", GREEN, ease_out_cubic(lt / 0.45))
    # 主题色点：从卡片右下角依次弹入，停成一排。
    colors = ["#22D3A6", "#4F9CF9", "#F5A524", "#EC4899", "#A78BFA"]
    names = ["森林绿", "湖泊蓝", "落日橙", "樱粉", "霓虹紫"]
    lp = ease_out_cubic((lt - 0.75) / 0.5)
    if lp > 0:
        text(d, (1120, 902), "主色调", font(FONT_CN, 18), (128, 146, 143, int(210 * lp)), "rm")
    for i, c in enumerate(colors):
        p = spring((lt - 0.8 - i * 0.1) / 0.7)
        if p <= 0:
            continue
        cx = 1176 + i * 96
        cy = 900
        r = 18 * p
        col = tuple(int(c[1:][j:j + 2], 16) for j in (0, 2, 4))
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(col[0], col[1], col[2], int(240 * p)))
        d.ellipse([cx - r - 7, cy - r - 7, cx + r + 7, cy + r + 7],
                  outline=(255, 255, 255, int(60 * p)), width=1)
    img = draw_caption(img, lt, "主题色、图标、布局，都是你的", "五种主色调，改哪一项预览都立刻跟着变。")
    return fade(img, lt, dur)


def scene_outro(lt, dur):
    img = base_image()
    img = glow(img, W / 2, H / 2 - 60, 430, GREEN, 0.09 * ease_out_cubic(lt / 0.9))
    k = ease_out_cubic(lt / 0.6)
    img = draw_logo(img, W / 2, H / 2 - 168, 92, int(255 * k))
    d = ImageDraw.Draw(img)
    a = ease_out_cubic((lt - 0.25) / 0.7)
    if a > 0:
        text(d, (W / 2, H / 2 - 42), "Mineport", font(FONT_ENB, 62), (255, 255, 255, int(255 * a)), "mt")
        text(d, (W / 2, H / 2 + 46), "COMING SOON", font(FONT_ENB, 76),
             (255, 255, 255, int(255 * a)), "mt", 10)
    b = ease_out_cubic((lt - 0.7) / 0.8)
    if b > 0:
        text(d, (W / 2, H / 2 + 158), "简洁 · 流畅 · 兼容 · 个性", font(FONT_CN, 24),
             (GREEN[0], GREEN[1], GREEN[2], int(220 * b)), "mt", 5)
        text(d, (W / 2, H / 2 + 206), "Mineport · Android", font(FONT_EN, 20),
             (140, 158, 155, int(210 * b)), "mt")
        text(d, (W / 2, H / 2 + 268), "github.com/aa398oo/newM-j-A", font(FONT_EN, 20),
             (108, 126, 123, int(200 * b)), "mt")
        text(d, (W / 2, H / 2 + 330), "界面来自开发中版本，不代表最终品质", font(FONT_CN, 17),
             (96, 112, 109, int(180 * b)), "mt", 2)
    return fade(img, lt, dur, 0.4, 1.2)


_VIGNETTE = None
_GRAIN = []


def vignette_mask():
    global _VIGNETTE
    if _VIGNETTE is not None:
        return _VIGNETTE
    m = Image.new("L", (W, H), 0)
    px = m.load()
    cx, cy = W / 2, H / 2
    maxd = math.sqrt(cx * cx + cy * cy)
    for y in range(H):
        for x in range(W):
            d = math.sqrt((x - cx) ** 2 + (y - cy) ** 2) / maxd
            px[x, y] = int(150 * clamp((d - 0.42) / 0.58) ** 1.6)
    _VIGNETTE = m
    return m


def grain_layer():
    global _GRAIN
    if _GRAIN:
        return _GRAIN
    import random
    rnd = random.Random(20261205)
    w, h = W, H
    for _ in range(3):
        g = Image.new("L", (w, h))
        g.putdata([rnd.randint(96, 160) for _ in range(w * h)])
        _GRAIN.append(g)
    return _GRAIN


def add_vignette(img):
    mask = vignette_mask()
    dark = Image.new("RGB", img.size, (0, 0, 0))
    return Image.composite(dark, img, mask)


def add_grain(img, idx):
    layers = grain_layer()
    g = layers[idx % len(layers)]
    # 每帧水平位移，避免颗粒静止成脏点
    off = (idx * 37) % W
    tile = Image.new("L", (W, H))
    tile.paste(g, (-off, 0))
    tile.paste(g, (W - off, 0))
    return Image.blend(img, Image.merge("RGB", (tile, tile, tile)), 0.045)


def draw_hud(img, idx, lt, dur):
    """右上角章节号 + 顶部细进度条（借 weapp-vite 快剪的分镜编号感）。"""
    d = ImageDraw.Draw(img)
    a = int(255 * ease_out_cubic(lt / 0.4))
    text(d, (CARD_X + CARD_W, 66), "%02d / 04" % idx, font(FONT_EN, 17), (120, 138, 135, a), "ra", 4)
    y = 92
    d.line([(CARD_X, y), (CARD_X + CARD_W, y)], fill=(255, 255, 255, 26), width=1)
    p = clamp(lt / dur)
    d.line([(CARD_X, y), (CARD_X + CARD_W * p, y)], fill=(GREEN[0], GREEN[1], GREEN[2], int(170 * clamp(lt / 0.5))), width=2)
    return img


SCENES = [
    (2.4, scene_intro),
    (4.6, scene_minimal),
    (4.6, scene_fluid),
    (4.6, scene_compat),
    (4.6, scene_personal),
    (3.2, scene_outro),
]
assert abs(sum(s[0] for s in SCENES) - DUR) < 1e-6, sum(s[0] for s in SCENES)


def scene_at(t):
    acc = 0.0
    for i, (dur, fn) in enumerate(SCENES):
        if t < acc + dur:
            return i, fn, t - acc, dur
        acc += dur
    return len(SCENES) - 1, SCENES[-1][1], SCENES[-1][0], SCENES[-1][0]


def render_frame(t):
    idx, fn, lt, dur = scene_at(t)
    img = fn(lt, dur).convert("RGB")
    if 1 <= idx <= 4:
        img = draw_hud(img, idx, lt, dur)
    img = add_vignette(img)
    img = add_grain(img, int(t * FPS))
    return img


def main():
    os.makedirs(FRAME_DIR, exist_ok=True)
    args = sys.argv[1:]
    if "--stills" in args:
        os.makedirs(STILL_DIR, exist_ok=True)
        marks = [0.9, 4.4, 5.0, 9.4, 13.0, 16.0, 18.4, 21.2, 23.0]
        for t in marks:
            img = render_frame(t)
            img.save(os.path.join(STILL_DIR, "t%04.1f.png" % t))
            print("still", t, flush=True)
        return
    a, b = 0, FRAMES
    if "--from" in args:
        a = int(args[args.index("--from") + 1])
    if "--to" in args:
        b = int(args[args.index("--to") + 1])
    for i in range(a, b):
        img = render_frame(i / FPS)
        img.save(os.path.join(FRAME_DIR, "%04d.jpg" % i), quality=92, subsampling=1)
        if i % 60 == 0:
            print("frame", i, flush=True)


if __name__ == "__main__":
    main()
