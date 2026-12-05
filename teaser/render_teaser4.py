# -*- coding: utf-8 -*-
"""超 · 先行预告 II · 界面动画版（teaser4）

界面 100% 由代码绘制（不贴真机截图），逐帧渲染 1600x720 的 Mineport 界面，
再套设备外框、背景网格、颗粒、暗角与章节 HUD，合成 1920x1080 / 30fps。

用法：
    python render_teaser4.py --stills        # 关键帧到 stills4/
    python render_teaser4.py                 # 全片到 frames4/
    python render_teaser4.py --from 0 --to 180
"""
import os
import sys
import math
import random

from PIL import Image, ImageDraw, ImageFont

W, H = 1920, 1080
FPS = 30
DUR = 27.0

UI_W, UI_H = 1600, 720
CARD_X, CARD_Y = 160, 118
BEZEL = 14
RADIUS = 24

HERE = os.path.dirname(os.path.abspath(__file__))
FRAME_DIR = os.path.join(HERE, "frames4")
STILL_DIR = os.path.join(HERE, "stills4")

FONT_CN = "C:/Windows/Fonts/msyh.ttc"
FONT_CN_B = "C:/Windows/Fonts/msyhbd.ttc"
FONT_EN = "C:/Windows/Fonts/segoeuib.ttf"

BG_TOP = (10, 18, 16)
BG_BOT = (5, 9, 8)
GREEN = (34, 211, 166)

INK = (16, 20, 24)
INK_2 = (83, 96, 108)
INK_3 = (140, 152, 166)
BG_UI = (244, 248, 255)
CARD = (255, 255, 255)
LINE = (227, 234, 245)
SOFT = (232, 240, 255)
CHIP_BG = (234, 241, 252)

FABRIC = (232, 201, 160)
FORGE = (232, 122, 60)
VANILLA = (160, 168, 180)

THEMES = [
    ("森林绿", (34, 211, 166)),
    ("湖泊蓝", (30, 94, 255)),
    ("落日橙", (240, 138, 36)),
    ("樱粉", (236, 72, 153)),
    ("霓虹紫", (167, 139, 250)),
]

RAIL_W = 148
CX = RAIL_W + 30
RIGHT = UI_W - 30

_font_cache = {}


def font(px, bold=False, en=False):
    key = (px, bold, en)
    if key in _font_cache:
        return _font_cache[key]
    path = FONT_EN if en else (FONT_CN_B if bold else FONT_CN)
    f = ImageFont.truetype(path, px)
    _font_cache[key] = f
    return f


def clamp(v, a=0.0, b=1.0):
    return a if v < a else b if v > b else v


def lerp(a, b, t):
    return a + (b - a) * t


def lerp_color(c1, c2, t):
    t = clamp(t)
    return tuple(int(round(lerp(c1[i], c2[i], t))) for i in range(3))


def shade(c, k):
    return tuple(max(0, min(255, int(v * k))) for v in c)


def ease_out(t):
    t = clamp(t)
    return 1 - (1 - t) ** 3


def ease_in(t):
    t = clamp(t)
    return t ** 3


def ease_in_out(t):
    t = clamp(t)
    return t * t * (3 - 2 * t)


def spring(t):
    t = clamp(t)
    return 1 - math.exp(-6.2 * t) * math.cos(11.0 * t)


def back_out(t, s=1.4):
    t = clamp(t)
    return 1 + (s + 1) * (t - 1) ** 3 + s * (t - 1) ** 2


def staggered(t, i, step):
    return clamp((t - i * step) / 0.55)


def text(d, xy, s, f, fill, anchor="la", spacing=0):
    if spacing == 0:
        d.text(xy, s, font=f, fill=fill, anchor=anchor)
        return
    widths = [d.textlength(ch, font=f) for ch in s]
    total = sum(widths) + spacing * (len(s) - 1)
    x, y = xy
    if anchor[0] == "m":
        x -= total / 2
    elif anchor[0] == "r":
        x -= total
    for ch, w in zip(s, widths):
        d.text((x, y), ch, font=f, fill=fill, anchor="l" + anchor[1])
        x += w + spacing


def rr(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def tri_down(d, x, y, size, color):
    d.polygon([(x - size, y - size * 0.5), (x + size, y - size * 0.5), (x, y + size * 0.6)], fill=color)


def gradient(size, top, bottom):
    w, h = size
    img = Image.new("RGB", (1, h))
    px = img.load()
    for y in range(h):
        px[0, y] = lerp_color(top, bottom, y / max(1, h - 1))
    return img.resize((w, h), Image.BILINEAR)


# ---------------------------------------------------------------- 背景与质感
def base_background():
    img = gradient((W, H), BG_TOP, BG_BOT).convert("RGBA")
    grid = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grid)
    for x in range(0, W + 96, 96):
        gd.line([(x, 0), (x, H)], fill=(255, 255, 255, 6))
    for y in range(0, H + 96, 96):
        gd.line([(0, y), (W, y)], fill=(255, 255, 255, 6))
    return Image.alpha_composite(img, grid)


def glow(cx, cy, radius, color, alpha):
    size = 240
    small = Image.new("L", (size, size), 0)
    sd = ImageDraw.Draw(small)
    r = size / 2
    for i in range(36, 0, -1):
        k = i / 36
        sd.ellipse([r - r * k, r - r * k, r + r * k, r + r * k], fill=int(alpha * (1 - k) ** 2))
    small = small.resize((int(radius * 2), int(radius * 2)), Image.BILINEAR)
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    tint = Image.new("RGBA", small.size, tuple(color) + (255,))
    tint.putalpha(small)
    layer.paste(tint, (int(cx - radius), int(cy - radius)), tint)
    return layer


VIGNETTE = None


def vignette_mask():
    global VIGNETTE
    if VIGNETTE is not None:
        return VIGNETTE
    small = Image.new("L", (240, 135), 0)
    sd = ImageDraw.Draw(small)
    cx, cy = 120, 67.5
    maxd = (120 ** 2 + 67.5 ** 2) ** 0.5
    for y in range(135):
        for x in range(240):
            d_ = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5 / maxd
            sd.point((x, y), fill=int(150 * clamp((d_ - 0.42) / 0.58) ** 1.6))
    VIGNETTE = small.resize((W, H), Image.BICUBIC)
    return VIGNETTE


def add_vignette(img):
    dark = Image.new("RGBA", (W, H), (0, 0, 0, 255))
    dark.putalpha(vignette_mask())
    return Image.alpha_composite(img, dark)


_grain_cache = []


def grain_layers():
    if _grain_cache:
        return _grain_cache
    rnd = random.Random(20261205)
    for _ in range(2):
        g = Image.new("L", (W // 2, H // 2))
        px = g.load()
        for y in range(H // 2):
            for x in range(W // 2):
                px[x, y] = 96 + rnd.randrange(64)
        _grain_cache.append(g.resize((W, H), Image.NEAREST))
    return _grain_cache


def add_grain(img, idx):
    g = grain_layers()[idx % 2]
    return Image.blend(img.convert("RGB"), g.convert("RGB"), 0.05).convert("RGBA")


# ---------------------------------------------------------------- UI 组件
def draw_rail(d, accent, active, appear=1.0):
    d.rectangle([0, 0, RAIL_W, UI_H], fill=(250, 252, 255))
    d.line([(RAIL_W, 0), (RAIL_W, UI_H)], fill=LINE, width=1)
    items = [("play", "启动"), ("down", "下载"), ("gear", "设置"), ("palette", "个性化"), ("dots", "更多")]
    top = 108
    a = int(255 * appear)
    for i, (glyph, label) in enumerate(items):
        y = top + i * 92
        sel = i == active
        col = accent if sel else INK_2
        if sel:
            d.rounded_rectangle([0, y + 4, 4, y + 70], radius=2, fill=tuple(accent) + (a,))
        cx, cy = 60, y + 24
        c = tuple(col) + (a,)
        if glyph == "play":
            d.polygon([(cx - 8, cy - 11), (cx + 12, cy), (cx - 8, cy + 11)], fill=c)
        elif glyph == "down":
            d.line([(cx, cy - 12), (cx, cy + 5)], fill=c, width=4)
            d.line([(cx - 9, cy - 3), (cx, cy + 7), (cx + 9, cy - 3)], fill=c, width=4)
            d.line([(cx - 11, cy + 13), (cx + 11, cy + 13)], fill=c, width=4)
        elif glyph == "gear":
            d.ellipse([cx - 8, cy - 8, cx + 8, cy + 8], outline=c, width=3)
            d.ellipse([cx - 3, cy - 3, cx + 3, cy + 3], fill=c)
            for k in range(6):
                ang = k * math.pi / 3
                d.line([(cx + math.cos(ang) * 9, cy + math.sin(ang) * 9),
                        (cx + math.cos(ang) * 13, cy + math.sin(ang) * 13)], fill=c, width=3)
        elif glyph == "palette":
            d.ellipse([cx - 12, cy - 12, cx + 12, cy + 12], outline=c, width=3)
            for k, cc in enumerate([(34, 211, 166), (30, 94, 255), (240, 138, 36)]):
                d.ellipse([cx - 6 + k * 6, cy - 4, cx - 2 + k * 6, cy + 1], fill=cc + (a,))
        else:
            for k in range(3):
                d.ellipse([cx - 11 + k * 8, cy - 3, cx - 6 + k * 8, cy + 3], fill=c)
        text(d, (60, y + 48), label, font(19), tuple(col) + (a,), anchor="ma")
    text(d, (60, UI_H - 30), "v0.1.0-alpha", font(14), (150, 160, 172) + (a,), anchor="ma")


def iso_cube(d, cx, cy, s, face, top_face, side_face):
    h = s * 0.58
    d.polygon([(cx, cy - h), (cx + s, cy - h / 2), (cx, cy), (cx - s, cy - h / 2)], fill=top_face)
    d.polygon([(cx - s, cy - h / 2), (cx, cy), (cx, cy + h), (cx - s, cy + h / 2)], fill=face)
    d.polygon([(cx, cy), (cx + s, cy - h / 2), (cx + s, cy + h / 2), (cx, cy + h)], fill=side_face)


def loader_chip(d, x, y, label, color, alpha=255, fs=19):
    w = d.textlength(label, font=font(fs)) + 22
    rr(d, [x, y, x + w, y + fs + 13], int((fs + 13) * 0.28), fill=tuple(color) + (int(alpha * 0.3),))
    text(d, (x + w / 2, y + (fs + 13) / 2 - 1), label, font(fs), INK + (alpha,), anchor="mm")
    return w


HERO_BTN = (0, 0)


def hero_card(img, x, y, w, h, inst, accent, t_in=1.0, press=0.0):
    global HERO_BTN
    a = int(255 * clamp(t_in))
    if a <= 4:
        return
    d = ImageDraw.Draw(img)
    rr(d, [x, y, x + w, y + h], RADIUS, fill=CARD + (a,), outline=LINE + (a,), width=2)

    cover_h = int(h * 0.56)
    cover = Image.new("RGBA", (int(w - 4), cover_h), (0, 0, 0, 0))
    cd = ImageDraw.Draw(cover)
    for i in range(cover_h):
        k = i / max(1, cover_h - 1)
        if k < 0.7:
            c = lerp_color(accent, shade(accent, 0.9), k / 0.7)
        else:
            c = lerp_color(shade(accent, 0.9), CARD, (k - 0.7) / 0.3)
        cd.line([(0, i), (cover.size[0], i)], fill=c + (255,))
    mask = Image.new("L", cover.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, cover.size[0], cover.size[1]], radius=RADIUS - 6, fill=255)
    img.paste(cover, (int(x + 2), int(y + 2)), mask)

    cube = Image.new("RGBA", cover.size, (0, 0, 0, 0))
    iso_cube(ImageDraw.Draw(cube), cover.size[0] * 0.68, cover.size[1] * 0.44, 74,
             shade(accent, 0.52) + (255,), shade(accent, 0.86) + (255,), shade(accent, 0.36) + (255,))
    img.paste(cube, (int(x + 2), int(y + 2)), cube)

    text(d, (x + w - 22, y + 16), inst["mc"], font(44, True), (255, 255, 255, 30), anchor="ra")
    text(d, (x + 24, y + cover_h * 0.52), inst["name"], font(34, True), (255, 255, 255, 245), anchor="la")
    text(d, (x + 24, y + cover_h * 0.52 + 46), inst["subtitle"], font(19), (255, 255, 255, 232), anchor="la")

    iy = y + cover_h + 18
    cw = loader_chip(d, x + 24, iy, inst["loader"], inst["color"], alpha=a)
    text(d, (x + 24 + cw + 14, iy + 15), "内存 3072 MB", font(18), INK_2 + (a,), anchor="lm")
    gx, gy = x + w - 42, iy + 15
    d.ellipse([gx - 10, gy - 10, gx + 10, gy + 10], outline=INK_2 + (a,), width=3)
    d.ellipse([gx - 3, gy - 3, gx + 3, gy + 3], fill=INK_2 + (a,))

    by = iy + 48
    bh = 64 - 6 * press
    bx0, bx1 = x + 24, x + w - 24
    rr(d, [bx0, by, bx1, by + bh], bh / 2, fill=tuple(accent) + (a,))
    cx = (bx0 + bx1) / 2 - 44
    cy = by + bh / 2
    d.polygon([(cx - 8, cy - 14), (cx + 14, cy), (cx - 8, cy + 14)], fill=(255, 255, 255, a))
    text(d, (cx + 30, cy), "启动游戏", font(26, True), (255, 255, 255, a), anchor="lm")
    HERO_BTN = ((bx0 + bx1) / 2, by + bh / 2)

    cy2 = by + 84
    labels = [inst.get("mods", "2 模组"), "+ 加光影", "轮盘 √"]
    cx2 = x + 24
    for lab in labels:
        tw = d.textlength(lab, font=font(19))
        rr(d, [cx2, cy2, cx2 + tw + 30, cy2 + 36], 18, fill=CHIP_BG + (a,))
        text(d, (cx2 + tw / 2 + 15, cy2 + 18), lab, font(19), tuple(accent) + (a,), anchor="mm")
        cx2 += tw + 30 + 12


def gallery_card(d, x, y, w, h, inst, active, accent, t_in=1.0, pop=0.0):
    a = int(255 * clamp(t_in))
    if a <= 4:
        return
    s = 1.0 + 0.012 * pop
    w2, h2 = w * s, h * s
    x2, y2 = x - (w2 - w) / 2, y - (h2 - h) / 2
    rr(d, [x2, y2, x2 + w2, y2 + h2], 18, fill=CARD + (a,),
       outline=(tuple(accent) if active else LINE) + (a,), width=4 if active else 1)
    pad = 16
    cw = loader_chip(d, x2 + pad, y2 + pad, inst["loader"], inst["color"], alpha=a, fs=17)
    if active:
        text(d, (x2 + w2 - pad, y2 + pad + 15), "当前", font(18), tuple(accent) + (a,), anchor="rm")
    text(d, (x2 + pad, y2 + 82), inst["name"], font(28, True), INK + (a,), anchor="lm")
    text(d, (x2 + pad, y2 + 118), inst["short"], font(18), INK_2 + (a,), anchor="lm")


def new_card(d, x, y, w, h, accent, t_in=1.0):
    a = int(255 * clamp(t_in) * 0.9)
    if a <= 4:
        return
    rr(d, [x, y, x + w, y + h], 18, fill=CARD + (a,), outline=LINE + (a,), width=2)
    cx, cy = x + w / 2, y + h / 2 - 12
    d.line([(cx - 16, cy), (cx + 16, cy)], fill=tuple(accent) + (a,), width=4)
    d.line([(cx, cy - 16), (cx, cy + 16)], fill=tuple(accent) + (a,), width=4)
    text(d, (cx, cy + 34), "新建版本", font(19), tuple(accent) + (a,), anchor="mm")


INSTS = [
    dict(name="1.20.1", short="1.20.1 · Fabric", subtitle="Fabric fabric-loader-0.20.1-1.20.1",
         mc="1.20.1", loader="Fabric", color=FABRIC, mods="2 模组"),
    dict(name="原版 1.20.1", short="1.20.1 · 原版", subtitle="纯原版，无加载器",
         mc="1.20.1", loader="原版", color=VANILLA, mods="0 模组"),
    dict(name="1.20.1", short="1.20.1 · Forge", subtitle="Forge forge-47.2.0",
         mc="1.20.1", loader="Forge", color=FORGE, mods="0 模组"),
    dict(name="26.4-pre-2", short="26.4-pre-2 · Fabric", subtitle="Fabric fabric-loader-0.20.1-26.4-pre-2",
         mc="26.4", loader="Fabric", color=FABRIC, mods="0 模组"),
]


def screen_home(accent, t, press_btn=0.0, active=0, fade_hero=1.0):
    img = Image.new("RGBA", (UI_W, UI_H), BG_UI + (255,))
    ui = Image.new("RGBA", (UI_W, UI_H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ui)
    draw_rail(d, accent, 0, appear=clamp(t / 0.55))

    head_in = clamp((t - 0.2) / 0.5)
    hx = CX - 24 * (1 - ease_out(head_in))
    a_h = int(255 * head_in)
    title = "启动"
    text(d, (hx, 54), title, font(44, True), INK + (a_h,), anchor="lm")
    tw = d.textlength(title, font=font(44, True))
    text(d, (hx + tw + 16, 56), "1.20.1 · Fabric fabric-loader-0.20.1-1.20.1", font(20), INK_2 + (a_h,), anchor="lm")

    # hero
    hero_t = clamp((t - 0.3) / 0.7)
    hy = 96 + 22 * (1 - ease_out(hero_t))
    hs = 0.975 + 0.025 * spring(hero_t)
    hw, hh = 793 * hs, 566 * hs
    hx0 = CX - (hw - 793) / 2
    hy0 = hy - (hh - 566) / 2
    hero_card(ui, hx0, hy0, hw, hh, INSTS[active], accent, t_in=hero_t * fade_hero, press=press_btn)

    # 版本画廊
    gx0 = CX + 793 + 24
    gw = RIGHT - gx0
    text(d, (gx0, 112), "版本", font(23), INK + (int(255 * clamp((t - 0.55) / 0.45)),), anchor="lm")
    text(d, (gx0 + gw, 112), "管理", font(19), tuple(accent) + (int(255 * clamp((t - 0.55) / 0.45)),), anchor="rm")

    cw = (gw - 14) / 2
    ch = 168
    for i, inst in enumerate(INSTS):
        ci = staggered(t, 0.62 + i * 0.1, 0.09)
        if ci <= 0:
            continue
        cx = gx0 + (i % 2) * (cw + 14)
        cy = 136 + (i // 2) * (ch + 14) + (1 - spring(ci)) * 22
        pop = math.sin(clamp((t - 1.8) / 0.45) * math.pi) if i == active and t > 1.8 else 0.0
        gallery_card(d, cx, cy, cw, ch, inst, i == active, accent, t_in=ci, pop=pop)

    ni = staggered(t, 0.62 + 4 * 0.1, 0.09)
    if ni > 0:
        nx = gx0 + (4 % 2) * (cw + 14) if False else gx0 + cw + 14
        new_card(d, nx, 136 + 2 * (ch + 14), cw, ch, accent, t_in=ni)
    img.alpha_composite(ui)
    return img


DOWNLOAD_STATE = {}


def screen_downloads(accent, t, scroll=0.0, collapse=0.0, tab=1, tab_from=0, tab_k=0.0):
    img = Image.new("RGBA", (UI_W, UI_H), BG_UI + (255,))
    ui = Image.new("RGBA", (UI_W, UI_H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ui)
    draw_rail(d, accent, 1, appear=1.0)

    lift = 46 * collapse
    a_top = int(255 * clamp(1 - collapse * 1.35))
    a_tabs = int(255 * clamp(1 - collapse * 1.8))

    y_title = 54 - lift * 0.35
    text(d, (CX, y_title), "下载", font(44, True), INK + (a_top,), anchor="lm")
    tw0 = d.textlength("下载", font=font(44, True))
    tw = d.textlength("1.20.1 · Fabric", font=font(22))
    cx0 = CX + tw0 + 16
    rr(d, [cx0, y_title - 24, cx0 + tw + 50, y_title + 24], 24, fill=SOFT + (a_top,))
    text(d, (cx0 + 22, y_title), "1.20.1 · Fabric", font(22), tuple(accent) + (a_top,), anchor="lm")
    tri_down(d, cx0 + tw + 34, y_title, 7, tuple(accent) + (a_top,))
    text(d, (RIGHT, y_title), "刷新", font(21), tuple(accent) + (a_top,), anchor="rm")

    tabs = ["版本", "模组", "光影", "材质", "地图"]
    y0 = 100 - lift
    rects = []
    x = CX
    for lab in tabs:
        w = d.textlength(lab, font=font(22)) + 46
        rects.append((x, y0, x + w, y0 + 46))
        x += w + 10

    if tab_k > 0:
        bx0 = lerp(rects[tab_from][0], rects[tab][0], ease_in_out(tab_k))
        bw = lerp(rects[tab_from][2] - rects[tab_from][0], rects[tab][2] - rects[tab][0], ease_in_out(tab_k))
        for i, (rx0, ry0, rx1, ry1) in enumerate(rects):
            if i not in (tab_from, tab):
                rr(d, [rx0, ry0, rx1, ry1], 23, fill=CHIP_BG + (a_tabs,))
        rr(d, [bx0, y0 - 2, bx0 + bw, y0 + 48], 25, fill=tuple(accent) + (a_tabs,))
        for i, lab in enumerate(tabs):
            if i in (tab_from, tab):
                continue
            rx0, ry0, rx1, ry1 = rects[i]
            text(d, ((rx0 + rx1) / 2, (ry0 + ry1) / 2), lab, font(22), INK_2 + (a_tabs,), anchor="mm")
        # 旧 tab 淡出白字 / 新 tab 淡入白字
        for i, k in ((tab_from, 1 - tab_k), (tab, tab_k)):
            rx0, ry0, rx1, ry1 = rects[i]
            text(d, ((rx0 + rx1) / 2, (ry0 + ry1) / 2), tabs[i], font(22),
                 (255, 255, 255, int(255 * k * (a_tabs / 255))), anchor="mm")
    else:
        for i, (rx0, ry0, rx1, ry1) in enumerate(rects):
            on = i == tab
            rr(d, [rx0, ry0, rx1, ry1], 23, fill=(tuple(accent) if on else CHIP_BG) + (a_tabs,))
            text(d, ((rx0 + rx1) / 2, (ry0 + ry1) / 2), tabs[i], font(22),
                 (255, 255, 255, a_tabs) if on else INK_2 + (a_tabs,), anchor="mm")

    # 搜索框
    a_s = int(255 * clamp(1 - collapse * 1.9))
    ry = 168 - lift
    rr(d, [CX, ry, CX + 660, ry + 62], 31, fill=CARD + (a_s,), outline=LINE + (a_s,), width=2)
    d.ellipse([CX + 26, ry + 19, CX + 46, ry + 39], outline=INK_2 + (a_s,), width=3)
    d.line([(CX + 42, ry + 35), (CX + 51, ry + 44)], fill=INK_2 + (a_s,), width=3)
    text(d, (CX + 66, ry + 31), "搜模组，如 sodium", font(21), (150, 162, 175) + (a_s,), anchor="lm")
    text(d, (RIGHT, ry + 31), "只看已装", font(20), tuple(accent) + (a_s,), anchor="rm")

    stat_y = 254 - lift
    text(d, (CX, stat_y), "目标 1.20.1 · Fabric（按 Fabric 过滤）· 共 20 条 · 已装 2", font(20),
         INK_2 + (a_s,), anchor="lm")

    list_top = 282 - lift
    list_bot = UI_H - 14
    cards = [
        ("Fabric API", "by modmuss50", "Lightweight and modular API providing common hooks and interoperability measures", "3 亿", "今天", "前置库", True),
        ("Sodium", "by jellysquid3", "A high-performance rendering engine for Minecraft, which greatly improves frame rates", "2.6 亿", "6 天前", "FABRIC", True),
        ("Iris Shaders", "by coderbot", "A modern shader pack loader for Minecraft intended to be compatible with existing OptiFine shader packs", "2.0 亿", "2 个月前", "装饰", False),
        ("FerriteCore", "by malte0811", "Reduces memory usage and improves performance by optimizing Minecraft's memory footprint", "8000 万", "1 年前", "优化", False),
        ("Lithium", "by jellysquid3", "No-compromises game logic and performance optimization mod for Minecraft", "1.2 亿", "4 个月前", "优化", False),
    ]
    icon_cols = [(34, 211, 166), (30, 94, 255), (240, 138, 36), (236, 72, 153), (167, 139, 250)]
    card_h, gap = 170, 14
    clip = Image.new("L", (UI_W, UI_H), 0)
    ImageDraw.Draw(clip).rectangle([0, list_top, UI_W, list_bot], fill=255)
    layer = Image.new("RGBA", (UI_W, UI_H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    for i, (name, author, desc, dl, when, tag, installed) in enumerate(cards):
        cy = list_top - scroll + i * (card_h + gap)
        if cy + card_h < list_top - 4 or cy > list_bot + 4:
            continue
        rr(ld, [CX, cy, RIGHT, cy + card_h], 18, fill=CARD + (255,), outline=LINE + (255,), width=2)
        ic = icon_cols[i % len(icon_cols)]
        rr(ld, [CX + 18, cy + 24, CX + 106, cy + 112], 16, fill=tuple(ic) + (28,))
        ld.ellipse([CX + 46, cy + 52, CX + 78, cy + 84], fill=tuple(ic) + (255,))
        text(ld, (CX + 128, cy + 38), name, font(28, True), INK + (255,), anchor="lm")
        nx = CX + 128 + ld.textlength(name, font=font(28, True)) + 12
        if installed:
            rr(ld, [nx, cy + 22, nx + 62, cy + 54], 16, fill=(34, 211, 166, 34))
            text(ld, (nx + 31, cy + 38), "已装", font(18), (12, 122, 96, 255), anchor="mm")
        text(ld, (CX + 128, cy + 74), author, font(18), INK_2 + (255,), anchor="lm")
        text(ld, (CX + 128, cy + 108), desc[:58], font(19), (90, 102, 114, 255), anchor="lm")
        text(ld, (CX + 128, cy + 142), "↓ " + dl + "    " + when + "    " + tag, font(17), INK_3 + (255,), anchor="lm")
        if installed:
            text(ld, (RIGHT - 26, cy + 58), "重装", font(20), tuple(accent) + (255,), anchor="rm")
            text(ld, (RIGHT - 26, cy + 96), "卸载", font(20), (239, 68, 68, 255), anchor="rm")
        else:
            text(ld, (RIGHT - 26, cy + 76), "安装", font(20), tuple(accent) + (255,), anchor="rm")
    img.alpha_composite(ui)
    img.alpha_composite(Image.composite(layer, Image.new("RGBA", (UI_W, UI_H), (0, 0, 0, 0)), clip))
    return img


def screen_personalize(accent, t, sel=0):
    img = Image.new("RGBA", (UI_W, UI_H), BG_UI + (255,))
    ui = Image.new("RGBA", (UI_W, UI_H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ui)
    draw_rail(d, accent, 3, appear=1.0)
    text(d, (CX, 54), "个性化", font(44, True), INK + (255,), anchor="lm")

    lx, lw = CX, 636
    ly = 104
    rr(d, [lx, ly, lx + lw, ly + 226], 20, fill=CARD + (255,), outline=LINE + (255,), width=2)
    text(d, (lx + 26, ly + 44), "主题", font(27, True), INK + (255,), anchor="lm")
    text(d, (lx + 26, ly + 84), "浅色是默认（UX-15）；横屏大面积纯白会刺眼，", font(18), INK_2 + (255,), anchor="lm")
    text(d, (lx + 26, ly + 112), "所以底色是浅蓝灰。", font(18), INK_2 + (255,), anchor="lm")
    sx = lx + 26
    for i, lab in enumerate(["浅色", "深色", "跟随系统"]):
        w = d.textlength(lab, font=font(21)) + 40
        on = i == 0
        rr(d, [sx, ly + 138, sx + w, ly + 186], 24, fill=(SOFT if on else CARD) + (255,),
           outline=(tuple(accent) if on else LINE) + (255,), width=2)
        text(d, (sx + w / 2, ly + 162), lab, font(21), (tuple(accent) if on else INK_2) + (255,), anchor="mm")
        sx += w + 12

    ly2 = ly + 226 + 18
    rr(d, [lx, ly2, lx + lw, ly2 + 276], 20, fill=CARD + (255,), outline=LINE + (255,), width=2)
    text(d, (lx + 26, ly2 + 42), "主色调", font(27, True), INK + (255,), anchor="lm")
    text(d, (lx + 26, ly2 + 80), "只换强调色，背景与卡片保持中性。", font(18), INK_2 + (255,), anchor="lm")
    for i, (name, col) in enumerate(THEMES):
        cx = lx + 62 + i * 116
        cy = ly2 + 168
        d.ellipse([cx - 30, cy - 30, cx + 30, cy + 30], fill=col + (255,))
        if sel == i:
            d.ellipse([cx - 42, cy - 42, cx + 42, cy + 42], outline=tuple(col) + (255,), width=4)
        text(d, (cx, cy + 58), name, font(18), (INK if sel == i else INK_2) + (255,), anchor="mm")

    px = CX + lw + 22
    pw = RIGHT - px
    py, ph = 104, 520
    rr(d, [px, py, px + pw, py + ph], 20, fill=CARD + (255,), outline=LINE + (255,), width=2)
    text(d, (px + 26, py + 44), "预览", font(27, True), INK + (255,), anchor="lm")
    text(d, (px + 26, py + 82), "改哪一项这里立刻变，不用重启。", font(18), INK_2 + (255,), anchor="lm")
    mx, my, mw, mh = px + 26, py + 112, pw - 52, 372
    rr(d, [mx, my, mx + mw, my + mh], 16, fill=(250, 252, 255, 255), outline=LINE + (255,), width=2)
    rr(d, [mx, my, mx + 82, my + mh], 16, fill=CARD + (255,))
    d.rectangle([mx + 82, my + 16, mx + 82, my + 32], fill=CARD + (255,))
    text(d, (mx + 41, my + 36), "启动", font(15), tuple(accent) + (255,), anchor="mm")
    text(d, (mx + 41, my + 92), "下载", font(15), INK_2 + (255,), anchor="mm")
    text(d, (mx + 41, my + 148), "设置", font(15), INK_2 + (255,), anchor="mm")
    d.rounded_rectangle([mx, my + 20, mx + 4, my + 60], radius=2, fill=tuple(accent) + (255,))
    rr(d, [mx + 102, my + 24, mx + mw - 20, my + 104], 12, fill=CHIP_BG + (255,))
    text(d, (mx + 122, my + 52), "1.20.1 · Fabric", font(22, True), INK + (255,), anchor="lm")
    text(d, (mx + 122, my + 82), "内存 3072 MB", font(15), INK_2 + (255,), anchor="lm")
    rr(d, [mx + 102, my + 122, mx + mw - 20, my + 176], 27, fill=tuple(accent) + (255,))
    text(d, ((mx + 102 + mx + mw - 20) / 2, my + 149), "启动游戏", font(20, True), (255, 255, 255, 255), anchor="mm")
    for i in range(3):
        w = (mw - 20 - 102 - 24) / 3
        rr(d, [mx + 102 + i * (w + 12), my + 196, mx + 102 + i * (w + 12) + w, my + 240], 10, fill=CHIP_BG + (255,))
    rr(d, [mx + 102, my + 268, mx + mw - 20, my + 278], 5, fill=SOFT + (255,))
    rr(d, [mx + 102, my + 268, mx + 102 + (mw - 122) * 0.62, my + 278], 5, fill=tuple(accent) + (255,))
    img.alpha_composite(ui)
    return img


# ---------------------------------------------------------------- 场景包装
def card_panel(img, shot, alpha=1.0):
    cw, ch = shot.size
    pad = BEZEL
    pw, ph = cw + pad * 2, ch + pad * 2
    panel = Image.new("RGBA", (pw + 40, ph + 40), (0, 0, 0, 0))
    pd = ImageDraw.Draw(panel)
    rr(pd, [20, 20, 20 + pw, 20 + ph], RADIUS + pad, fill=(25, 31, 30, 255),
       outline=(255, 255, 255, 22), width=1)
    pd.ellipse([20 + pw / 2 - 5, 26, 20 + pw / 2 + 5, 36], fill=(12, 16, 15, 255))
    mask = Image.new("L", shot.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, cw, ch], radius=RADIUS, fill=255)
    panel.paste(shot, (20 + pad, 20 + pad), mask)
    if alpha < 0.999:
        panel.putalpha(int(255 * alpha))
    return panel


def draw_finger(d, x, y, alpha=1.0):
    r = 24
    d.ellipse([x - r - 8, y - r - 8, x + r + 8, y + r + 8], fill=(255, 255, 255, int(40 * alpha)))
    d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255, int(210 * alpha)))
    d.ellipse([x - r * 0.42, y - r * 0.42, x + r * 0.42, y + r * 0.42], fill=(255, 255, 255, int(150 * alpha)))


def draw_ripple(d, x, y, k, radius=110):
    if k <= 0 or k >= 1:
        return
    r = radius * ease_out(k)
    d.ellipse([x - r, y - r, x + r, y + r], outline=(255, 255, 255, int(130 * (1 - k))), width=3)


def draw_hud(img, idx, lt, dur):
    d = ImageDraw.Draw(img)
    text(d, (W - 74, 52), "%02d / 04" % idx, font(17, en=True), (120, 150, 140, 200), anchor="rm", spacing=2)
    d.line([(W - 300, 92), (W - 74, 92)], fill=(255, 255, 255, 18), width=1)
    d.line([(W - 300, 92), (W - 300 + 226 * clamp(lt / dur), 92)], fill=GREEN + (170,), width=2)


def caption(img, title, sub, alpha=1.0):
    d = ImageDraw.Draw(img)
    a = int(255 * clamp(alpha))
    text(d, (176, 900), title, font(46, True), (245, 250, 248, a), anchor="lm")
    text(d, (176, 954), sub, font(24), (150, 166, 160, int(230 * alpha)), anchor="lm")


def kicker(img, s, alpha=1.0):
    d = ImageDraw.Draw(img)
    d.rectangle([176, 84, 180, 112], fill=GREEN + (int(220 * alpha),))
    text(d, (196, 98), s, font(19), (150, 170, 160, int(230 * alpha)), anchor="lm", spacing=4)


def scene_ui(lt, dur, kind, shot, title, sub, hud_idx):
    img = base_background()
    img = Image.alpha_composite(img, glow(CARD_X + UI_W * 0.5, 520, 760, GREEN, 20))
    a = clamp(lt / 0.4) * clamp((dur - lt) / 0.35)
    panel = card_panel(img, shot, alpha=a)
    rise = 24 * (1 - ease_out(clamp(lt / 0.5)))
    img.alpha_composite(panel, (CARD_X - 20, int(CARD_Y - 20 + rise)))
    draw_hud(img, hud_idx, lt, dur)
    kicker(img, "界面动画 · " + kind, alpha=clamp(lt / 0.35))
    caption(img, title, sub, alpha=clamp((lt - 0.3) / 0.4) * clamp((dur - lt) / 0.3))
    return img


SCENES = [(3.0, "intro"), (5.0, "minimal"), (5.0, "fluid"), (5.0, "compat"), (5.0, "personal"), (4.0, "outro")]
assert abs(sum(s[0] for s in SCENES) - DUR) < 1e-6


def build_frame(idx):
    t = idx / FPS
    acc = 0.0
    name, lt = "outro", 0.0
    for d_, nm in SCENES:
        if t < acc + d_:
            name, lt = nm, t - acc
            break
        acc += d_

    if name == "intro":
        img = base_background()
        img = Image.alpha_composite(img, glow(W / 2, H / 2 - 40, 620, GREEN, 24))
        d = ImageDraw.Draw(img)
        logo = clamp(lt / 0.5)
        s = 0.88 + 0.12 * back_out(logo, 1.2)
        size = int(100 * s)
        lx, ly = W / 2, H / 2 - 150
        rr(d, [lx - size / 2, ly - size / 2, lx + size / 2, ly + size / 2], int(size * 0.26),
           fill=GREEN + (int(255 * logo),))
        m = size * 0.5
        if logo > 0.35:
            d.line([(lx - m * 0.72, ly + m * 0.62), (lx - m * 0.72, ly - m * 0.58), (lx, ly + m * 0.18),
                    (lx + m * 0.72, ly - m * 0.58), (lx + m * 0.72, ly + m * 0.62)],
                   fill=(255, 255, 255, int(255 * clamp((logo - 0.35) / 0.5))),
                   width=max(3, int(size * 0.1)), joint="curve")
        t1 = clamp((lt - 0.45) / 0.6)
        text(d, (W / 2, H / 2 + 16), "Mineport", font(82, True, en=True), (255, 255, 255, int(255 * t1)), anchor="mm")
        t2 = clamp((lt - 0.75) / 0.6)
        text(d, (W / 2, H / 2 + 86), "Minecraft Java 版 · Android 启动器", font(25), (150, 166, 160, int(235 * t2)), anchor="mm")
        t3 = clamp((lt - 1.2) / 0.5)
        text(d, (W / 2, H / 2 + 200), "超 · 先行预告 II", font(29), (120, 200, 170, int(235 * t3)), anchor="mm", spacing=8)
        t4 = clamp((lt - 1.55) / 0.5)
        text(d, (W / 2, H / 2 + 252), "全部界面，由代码逐帧绘制", font(21), (110, 126, 120, int(220 * t4)), anchor="mm", spacing=2)

    elif name == "minimal":
        press = 0.0
        if 2.35 <= lt < 2.55:
            press = (lt - 2.35) / 0.2
        elif 2.55 <= lt < 3.05:
            press = 1 - (lt - 2.55) / 0.5
        shot = screen_home(GREEN, lt, press_btn=press, active=0)
        img = scene_ui(lt, 5.0, "简洁", shot, "一屏，就是全部", "选版本、装模组、点启动——没有第二层菜单。", 1)
        bx, by = HERO_BTN
        fx, fy = CARD_X + bx + 250, CARD_Y + by
        if 2.3 <= lt < 3.7:
            fa = clamp((lt - 2.3) / 0.12) * clamp((3.7 - lt) / 0.35)
            dd = ImageDraw.Draw(img)
            draw_finger(dd, fx, fy, alpha=fa)
            draw_ripple(dd, fx, fy, clamp((lt - 2.45) / 0.7))
        if lt > 3.75:
            k = clamp((lt - 3.75) / 0.85)
            img = Image.alpha_composite(img, Image.new("RGBA", (W, H), (0, 0, 0, int(225 * k))))

    elif name == "fluid":
        scroll = 0.0
        if 1.5 <= lt < 3.4:
            scroll = 400 * ease_in_out((lt - 1.5) / 1.9)
        elif 3.4 <= lt < 4.1:
            scroll = 400 * (1 - ease_in_out((lt - 3.4) / 0.7))
        collapse = clamp(scroll / 400.0)
        tab_k = clamp((lt - 0.35) / 0.55)
        tab = 1 if lt >= 0.7 else 0
        tab_from = 0 if tab == 1 else 1
        shot = screen_downloads(GREEN, lt, scroll=scroll, collapse=collapse, tab=tab,
                                tab_from=0, tab_k=tab_k)
        img = scene_ui(lt, 5.0, "流畅", shot, "滑到哪，跟到哪", "列表上滑，标题与分类自动让位；回顶自动展开。", 2)
        if 1.4 <= lt < 3.2:
            k = clamp((lt - 1.4) / 1.8)
            fx = CARD_X + 1180
            fy = CARD_Y + 470 + 150 * ease_in_out(k)
            fa = clamp((lt - 1.4) / 0.15) * clamp((3.2 - lt) / 0.2)
            draw_finger(ImageDraw.Draw(img), fx, fy, alpha=fa)

    elif name == "compat":
        act = 0
        if lt >= 1.0:
            act = 1
        if lt >= 2.4:
            act = 3
        if lt >= 3.8:
            act = 2
        fade = 1.0
        for mark in (1.0, 2.4, 3.8):
            if 0 <= lt - mark < 0.22:
                fade = 0.55 + 0.45 * (abs(lt - mark - 0.11) / 0.11)
        shot = screen_home(GREEN, 4.0, active=act, fade_hero=fade)
        img = scene_ui(lt, 5.0, "兼容", shot, "Fabric · Forge · 原版", "每个版本独立一份存档，切换只是点一下。", 3)

    elif name == "personal":
        sel = 0
        for mark in (0.9, 1.9, 2.9, 3.9):
            if lt >= mark:
                sel += 1
        accent = THEMES[sel][1]
        # 主色之间平滑过渡
        if sel > 0:
            k = clamp((lt - (0.9 + (sel - 1) * 1.0)) / 0.35)
            accent = lerp_color(THEMES[sel - 1][1], THEMES[sel][1], ease_in_out(k))
        shot = screen_personalize(accent, lt, sel=sel)
        img = scene_ui(lt, 5.0, "个性", shot, "主题色，也是你的", "五种主色调，改哪一项预览都立刻跟着变。", 4)

    else:
        img = base_background()
        img = Image.alpha_composite(img, glow(W / 2, H / 2 - 30, 640, GREEN, 22))
        d = ImageDraw.Draw(img)
        t1 = clamp(lt / 0.55)
        s = 0.9 + 0.1 * back_out(t1, 1.1)
        size = int(90 * s)
        lx, ly = W / 2, H / 2 - 170
        rr(d, [lx - size / 2, ly - size / 2, lx + size / 2, ly + size / 2], int(size * 0.26),
           fill=GREEN + (int(255 * t1),))
        m = size * 0.5
        d.line([(lx - m * 0.72, ly + m * 0.62), (lx - m * 0.72, ly - m * 0.58), (lx, ly + m * 0.18),
                (lx + m * 0.72, ly - m * 0.58), (lx + m * 0.72, ly + m * 0.62)],
               fill=(255, 255, 255, int(255 * t1)), width=max(3, int(size * 0.1)), joint="curve")
        t2 = clamp((lt - 0.3) / 0.55)
        text(d, (W / 2, H / 2 - 24), "Mineport", font(62, True, en=True), (255, 255, 255, int(255 * t2)), anchor="mm")
        t3 = clamp((lt - 0.55) / 0.65)
        text(d, (W / 2, H / 2 + 90), "COMING SOON", font(74, True, en=True), (255, 255, 255, int(255 * t3)), anchor="mm", spacing=14)
        t4 = clamp((lt - 0.95) / 0.55)
        text(d, (W / 2, H / 2 + 168), "简洁 · 流畅 · 兼容 · 个性", font(23), (140, 200, 175, int(230 * t4)), anchor="mm", spacing=6)
        t5 = clamp((lt - 1.25) / 0.5)
        pw = 556
        rr(d, [W / 2 - pw / 2, H / 2 + 218, W / 2 + pw / 2, H / 2 + 276], 29,
           outline=(34, 211, 166, int(120 * t5)), width=2)
        text(d, (W / 2, H / 2 + 247), "github.com/aa398oo/newM-j-A", font(25, en=True),
             (120, 220, 190, int(255 * t5)), anchor="mm")
        t6 = clamp((lt - 1.65) / 0.55)
        text(d, (W / 2, H / 2 + 326), "界面由代码绘制，开发中版本", font(19), (110, 126, 120, int(210 * t6)), anchor="mm")

    img = add_vignette(img)
    img = add_grain(img, idx)
    if name in ("intro", "outro"):
        if name == "intro":
            f = clamp(lt / 0.4) * clamp((3.0 - lt) / 0.35)
        else:
            f = clamp(lt / 0.35) * clamp((4.0 - lt) / 0.7)
        img = Image.alpha_composite(img, Image.new("RGBA", (W, H), (0, 0, 0, int(255 * (1 - f)))))
    return img.convert("RGB")


def main():
    args = sys.argv[1:]
    if "--stills" in args:
        os.makedirs(STILL_DIR, exist_ok=True)
        for t in [1.0, 4.6, 6.6, 8.8, 10.6, 12.4, 14.8, 17.6, 19.6, 22.6, 25.2]:
            build_frame(int(t * FPS)).save(os.path.join(STILL_DIR, "s_%05.1f.png" % t))
            print("wrote", t, flush=True)
        return
    start, end = 0, int(DUR * FPS)
    if "--from" in args:
        start = int(args[args.index("--from") + 1])
    if "--to" in args:
        end = int(args[args.index("--to") + 1])
    os.makedirs(FRAME_DIR, exist_ok=True)
    for i in range(start, end):
        build_frame(i).save(os.path.join(FRAME_DIR, "%04d.jpg" % i), quality=92, subsampling=1)
        if i % 30 == 0:
            print("frame", i, flush=True)
    print("done", start, end)


if __name__ == "__main__":
    main()
