# -*- coding: utf-8 -*-
"""Mineport 先行预告 II：四个主题（简洁 / 流畅 / 兼容 / 个性）。

和第一支不同：这一支不出现任何真机截图，全部是程序画的抽象图形，
讲四个设计主题。1920x1080 / 30fps / 24s，Pillow 逐帧渲染。

跑法：
    python render_teaser2.py            # 渲染全部帧到 frames/
    python render_teaser2.py --stills   # 只出关键帧到 stills/
    python render_teaser2.py --from 0 --to 240   # 渲染区间（分块跑，避免单次太久）
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

W, H = 1920, 1080
FPS = 30
DUR = 24.0
FRAMES = int(DUR * FPS)

FONT_CN = r"C:\Windows\Fonts\msyh.ttc"
FONT_CNB = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_EN = r"C:\Windows\Fonts\seguisb.ttf"
FONT_ENB = r"C:\Windows\Fonts\segoeuib.ttf"

BG_TOP = (12, 20, 18)
BG_BOT = (6, 10, 9)
INK = (236, 243, 242)
INK_DIM = (150, 168, 165)
GREEN = (34, 211, 166)
GREEN_SOFT = (28, 120, 98)

FONT_CACHE = {}


def font(path, size):
    key = (path, size)
    if key not in FONT_CACHE:
        FONT_CACHE[key] = ImageFont.truetype(path, size)
    return FONT_CACHE[key]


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


def hexc(s):
    s = s.lstrip("#")
    return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))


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


def base_image(lt):
    """深绿渐变 + 极淡网格，作为每一帧的底。"""
    img = Image.new("RGB", (W, H), BG_BOT)
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / (H - 1)
        d.line([(0, y), (W, y)], fill=lerp_color(BG_TOP, BG_BOT, t))
    grid = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grid)
    step = 96
    for x in range(0, W + step, step):
        gd.line([(x, 0), (x, H)], fill=(120, 200, 180, 6))
    for y in range(0, H + step, step):
        gd.line([(0, y), (W, y)], fill=(120, 200, 180, 6))
    img = Image.alpha_composite(img.convert("RGBA"), grid).convert("RGB")
    return img


def glow(img, cx, cy, radius, color, alpha):
    """贴一层径向光晕：用小图放大，比逐像素快得多。"""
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
                a = int(alpha * (1 - r) ** 2.2 * 255)
                px[x, y] = (color[0], color[1], color[2], a)
    g = g.resize((radius * 2, radius * 2), Image.BILINEAR)
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    layer.paste(g, (int(cx - radius), int(cy - radius)), g)
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def rounded_panel(img, box, radius, fill=None, outline=None, width=1):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def draw_logo(img, cx, cy, s, alpha=255):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    r = s * 0.24
    d.rounded_rectangle([cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2], radius=r,
                        fill=(GREEN[0], GREEN[1], GREEN[2], alpha))
    lx, ty, by = cx - s * 0.22, cy - s * 0.20, cy + s * 0.22
    rx = cx + s * 0.22
    d.line([(lx, by), (lx, ty), (cx, cy + s * 0.035), (rx, ty), (rx, by)],
           fill=(255, 255, 255, alpha), width=max(3, int(s * 0.105)), joint="curve")
    return Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")


def fade_scene(img, lt, dur, edge_in=0.4, edge_out=0.4):
    a = 1.0
    if lt < edge_in:
        a = min(a, lt / edge_in)
    if lt > dur - edge_out:
        a = min(a, (dur - lt) / edge_out)
    a = clamp(a)
    if a >= 0.999:
        return img
    black = Image.new("RGB", img.size, (0, 0, 0))
    return Image.blend(black, img, a)


def scene_intro(lt, dur):
    img = base_image(lt)
    img = glow(img, W / 2, H / 2 - 40, 460, GREEN, 0.10 * ease_out_cubic(lt / 0.8))
    d = ImageDraw.Draw(img)
    k = ease_out_expo(lt / 0.7)
    logo_s = int(lerp(70, 120, spring(lt / 0.9)))
    img = draw_logo(img, W / 2, H / 2 - 150, logo_s, int(255 * k))
    d = ImageDraw.Draw(img)
    a = ease_out_cubic((lt - 0.35) / 0.6)
    if a > 0:
        text(d, (W / 2, H / 2 - 18), "Mineport", font(FONT_ENB, 92), (255, 255, 255, int(255 * a)), "mt")
        text(d, (W / 2, H / 2 + 88), "Minecraft Java 版 · Android 启动器", font(FONT_CN, 30),
             (178, 196, 192, int(255 * a)), "mt")
    b = ease_out_cubic((lt - 0.9) / 0.8)
    if b > 0:
        text(d, (W / 2, H / 2 + 210), "超 · 先行预告", font(FONT_CNB, 30), (GREEN[0], GREEN[1], GREEN[2], int(255 * b)), "mt", 6)
        words = "简洁 · 流畅 · 兼容 · 个性"
        text(d, (W / 2, H / 2 + 274), words, font(FONT_CN, 24), (120, 140, 136, int(200 * b)), "mt", 3)
    return img


def scene_minimal(lt, dur):
    """01 简洁：六张描边卡片依次落位，内部只有粗细不同的横线。"""
    img = base_image(lt)
    d = ImageDraw.Draw(img)
    a_in = ease_out_cubic(lt / 0.5)
    text(d, (150, 330), "01", font(FONT_ENB, 26), (GREEN[0], GREEN[1], GREEN[2], int(230 * a_in)), "la", 8)
    text(d, (148, 376), "简洁", font(FONT_CNB, 92), (255, 255, 255, int(255 * a_in)), "la")
    text(d, (152, 512), "去掉多余的东西，", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")
    text(d, (152, 556), "只剩下你要做的选择。", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")

    cols, rows = 3, 2
    cw, ch, gap = 292, 176, 26
    ox, oy = 820, 300
    for i in range(cols * rows):
        st = 0.45 + i * 0.10
        p = ease_out_cubic((lt - st) / 0.55)
        if p <= 0:
            continue
        r, c = divmod(i, cols)
        x = ox + c * (cw + gap)
        y = oy + r * (ch + gap) + int((1 - p) * 26)
        alpha = int(255 * p)
        img = rounded_panel(img, [x, y, x + cw, y + ch], 18,
                            fill=(255, 255, 255, int(6 * p)),
                            outline=(120, 170, 160, int(38 * p)), width=1)
        d = ImageDraw.Draw(img)
        # 卡内三根线：一根主标题、两根说明，宽度递减更像文字。
        d.rounded_rectangle([x + 26, y + 34, x + cw - 26, y + 44], radius=5,
                            fill=(232, 240, 238, alpha))
        d.rounded_rectangle([x + 26, y + 66, x + cw - 60, y + 74], radius=4,
                            fill=(120, 142, 138, int(0.65 * alpha)))
        d.rounded_rectangle([x + 26, y + 90, x + cw - 96, y + 98], radius=4,
                            fill=(120, 142, 138, int(0.45 * alpha)))
        # 右上角一个小绿点：代表「当前选中」，也是唯一的彩色元素。
        if i == 0:
            d.ellipse([x + cw - 40, y + 30, x + cw - 26, y + 44], fill=(GREEN[0], GREEN[1], GREEN[2], alpha))

    # 一条细线从左扫到右，把「极简」的节奏收住。
    p = ease_in_out_cubic((lt - 1.35) / 0.9)
    if p > 0:
        d.line([(820, 726), (820 + (1820 - 820) * p, 726)], fill=(34, 211, 166, 150), width=2)
    return img


def _bezier(pts, t):
    (x0, y0), (x1, y1), (x2, y2), (x3, y3) = pts
    u = 1 - t
    x = u ** 3 * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t ** 3 * x3
    y = u ** 3 * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t ** 3 * y3
    return x, y


def scene_fluid(lt, dur):
    """02 流畅：一条贝塞尔曲线被「推」出来，圆点带着拖尾滑过；底部一条律动的帧条形。"""
    img = base_image(lt)
    d = ImageDraw.Draw(img)
    a_in = ease_out_cubic(lt / 0.5)
    text(d, (150, 330), "02", font(FONT_ENB, 26), (GREEN[0], GREEN[1], GREEN[2], int(230 * a_in)), "la", 8)
    text(d, (148, 376), "流畅", font(FONT_CNB, 92), (255, 255, 255, int(255 * a_in)), "la")
    text(d, (152, 512), "每一次滚动、每一次点击，", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")
    text(d, (152, 556), "都跟手，也有回弹。", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")

    pts = [(830, 640), (1080, 430), (1420, 760), (1770, 470)]
    draw_p = ease_in_out_cubic((lt - 0.35) / 1.1)
    if draw_p > 0:
        steps = 90
        prev = _bezier(pts, 0)
        for i in range(1, steps + 1):
            t = i / steps
            if t > draw_p:
                break
            cur = _bezier(pts, t)
            fade = 0.35 + 0.65 * t
            d.line([prev, cur], fill=(int(34 * fade + 60), int(211 * fade + 20), int(166 * fade + 30), 210), width=4)
            prev = cur

    # 圆点沿曲线运动：用 spring 起步、ease 收尾，看起来像被弹簧推出去。
    run = clamp((lt - 0.6) / 2.0)
    if run > 0:
        pos = ease_in_out_cubic(run)
        for k in range(10, 0, -1):
            tp = clamp(pos - k * 0.012)
            x, y = _bezier(pts, tp)
            r = 9 - k * 0.5
            d.ellipse([x - r, y - r, x + r, y + r], fill=(34, 211, 166, int(22 * (1 - k / 12))))
        x, y = _bezier(pts, pos)
        img = glow(img, x, y, 90, GREEN, 0.16)
        d = ImageDraw.Draw(img)
        d.ellipse([x - 11, y - 11, x + 11, y + 11], fill=(34, 211, 166, 255))
        d.ellipse([x - 4, y - 4, x + 4, y + 4], fill=(255, 255, 255, 235))

    # 底部帧条：48 根，高度随正弦起伏，代表稳定的帧节奏。
    bar_a = ease_out_cubic((lt - 0.5) / 0.6)
    if bar_a > 0:
        bx, by, n, bw = 830, 786, 36, 13
        for i in range(n):
            h = 12 + 30 * abs(math.sin(i * 0.42 + lt * 3.0))
            x = bx + i * (bw + 6)
            d.rounded_rectangle([x, by - h, x + bw, by], radius=4,
                                fill=(34, 211, 166, int(20 + 54 * bar_a * (i / n))))
    return img


def scene_compat(lt, dur):
    """03 兼容：三条不同速度的环 + 环上的加载器标签，最后收束到中心的 1.20.1。"""
    img = base_image(lt)
    d = ImageDraw.Draw(img)
    a_in = ease_out_cubic(lt / 0.5)
    text(d, (150, 330), "03", font(FONT_ENB, 26), (GREEN[0], GREEN[1], GREEN[2], int(230 * a_in)), "la", 8)
    text(d, (148, 376), "兼容", font(FONT_CNB, 92), (255, 255, 255, int(255 * a_in)), "la")
    text(d, (152, 512), "原版、Fabric、Forge，", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")
    text(d, (152, 556), "同一份存档，换着玩。", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")

    cx, cy = 1290, 560
    ring_a = ease_out_cubic((lt - 0.3) / 0.8)
    radii = [300, 232, 164]
    speeds = [0.30, -0.46, 0.62]
    labels = ["VANILLA", "FABRIC", "FORGE"]
    for i, r in enumerate(radii):
        if ring_a <= 0:
            continue
        box = [cx - r, cy - r, cx + r, cy + r]
        d.ellipse(box, outline=(120, 170, 160, int(26 * ring_a)), width=1)
        ang = lt * speeds[i] * 360
        start = (ang + i * 40) % 360
        d.arc(box, start=start, end=start + 74, fill=(34, 211, 166, int(150 * ring_a)), width=3)

    for i in range(3):
        p = ease_out_cubic((lt - 0.55 - i * 0.16) / 0.6)
        if p <= 0:
            continue
        ang = math.radians(lt * 26 + i * 120 - 90)
        r = radii[i]
        x = cx + math.cos(ang) * r
        y = cy + math.sin(ang) * r
        w = 92
        img = rounded_panel(img, [x - w, y - 15, x + w, y + 15], 15,
                            fill=(16, 30, 27, int(220 * p)),
                            outline=(50, 200, 165, int(120 * p)), width=1)
        d = ImageDraw.Draw(img)
        text(d, (x, y - 8), labels[i], font(FONT_ENB, 15), (222, 236, 232, int(240 * p)), "mt", 2)

    core = ease_out_expo((lt - 0.7) / 0.7)
    if core > 0:
        img = glow(img, cx, cy, 150, GREEN, 0.14 * core)
        d = ImageDraw.Draw(img)
        d.ellipse([cx - 84 * core, cy - 84 * core, cx + 84 * core, cy + 84 * core],
                  fill=(14, 26, 23, int(235 * core)), outline=(34, 211, 166, int(150 * core)), width=2)
        text(d, (cx, cy - 34), "1.20.1", font(FONT_ENB, 26), (255, 255, 255, int(255 * core)), "mt")
        text(d, (cx, cy + 12), "同一个世界", font(FONT_CN, 17), (150, 196, 186, int(230 * core)), "mt")
    return img


def scene_personal(lt, dur):
    """04 个性：五个主题色依次弹入，各自荡开一圈波纹，背景被染上对应的色调。"""
    img = base_image(lt)
    d = ImageDraw.Draw(img)
    a_in = ease_out_cubic(lt / 0.5)
    text(d, (150, 330), "04", font(FONT_ENB, 26), (GREEN[0], GREEN[1], GREEN[2], int(230 * a_in)), "la", 8)
    text(d, (148, 376), "个性", font(FONT_CNB, 92), (255, 255, 255, int(255 * a_in)), "la")
    text(d, (152, 512), "主题色、图标、布局，", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")
    text(d, (152, 556), "都可以换成你的。", font(FONT_CN, 30), (188, 202, 199, int(235 * a_in)), "la")

    colors = [GREEN, hexc("4F9CF9"), hexc("F5A524"), hexc("EC4899"), hexc("A78BFA")]
    names = ["森林绿", "湖泊蓝", "落日橙", "樱粉", "雾紫"]
    cx0, cy = 940, 620
    step = 168
    for i, col in enumerate(colors):
        p = spring((lt - 0.45 - i * 0.14) / 0.75)
        if p <= 0:
            continue
        x = cx0 + i * step
        r = 26 * p
        # 波纹：越晚出现的点波纹越小，避免末期太乱。
        wave = clamp((lt - 0.45 - i * 0.14) / 1.1)
        if 0 < wave < 1:
            wr = 26 + 66 * ease_out_cubic(wave)
            d.ellipse([x - wr, cy - wr, x + wr, cy + wr],
                      outline=(col[0], col[1], col[2], int(120 * (1 - wave))), width=2)
        img = glow(img, x, cy, 120, col, 0.10 * p)
        d = ImageDraw.Draw(img)
        d.ellipse([x - r, cy - r, x + r, cy + r], fill=(col[0], col[1], col[2], int(255 * clamp(p))))
        text(d, (x, cy + 62), names[i], font(FONT_CN, 22), (170, 188, 184, int(230 * clamp(p))), "mt")

    # 右上角一块「界面」示意：同一张卡片换三种主题色，说明个性是真染色，不是换个图标。
    p = ease_out_cubic((lt - 1.25) / 0.7)
    if p > 0:
        bx, by, bw2, bh = 1210, 250, 470, 200
        img = rounded_panel(img, [bx, by, bx + bw2, by + bh], 20,
                            fill=(15, 26, 24, int(225 * p)), outline=(60, 100, 92, int(110 * p)), width=1)
        d = ImageDraw.Draw(img)
        for k in range(3):
            col = colors[k]
            yy = by + 34 + k * 48
            d.rounded_rectangle([bx + 30, yy, bx + 30 + 150, yy + 30], radius=10,
                                fill=(col[0], col[1], col[2], int(200 * p)))
            d.rounded_rectangle([bx + 200, yy + 8, bx + bw2 - 40, yy + 22], radius=6,
                                fill=(210, 226, 222, int(70 * p)))
    return img


def scene_outro(lt, dur):
    img = base_image(lt)
    a = ease_out_cubic(lt / 0.7)
    img = glow(img, W / 2, H / 2 - 60, 420, GREEN, 0.10 * a)
    d = ImageDraw.Draw(img)
    img = draw_logo(img, W / 2, 300, 92, int(255 * a))
    d = ImageDraw.Draw(img)
    text(d, (W / 2, 400), "Mineport", font(FONT_ENB, 62), (255, 255, 255, int(255 * a)), "mt")
    b = ease_out_cubic((lt - 0.35) / 0.7)
    if b > 0:
        text(d, (W / 2, 512), "COMING SOON", font(FONT_ENB, 84), (255, 255, 255, int(255 * b)), "mt", 14)
        text(d, (W / 2, 632), "简洁 · 流畅 · 兼容 · 个性", font(FONT_CN, 30),
             (GREEN[0], GREEN[1], GREEN[2], int(220 * b)), "mt", 4)
        text(d, (W / 2, 700), "Mineport · Android", font(FONT_CN, 24), (150, 170, 166, int(200 * b)), "mt")
    c = ease_out_cubic((lt - 0.8) / 0.7)
    if c > 0:
        w2, h2 = 430, 56
        img = rounded_panel(img, [W / 2 - w2 / 2, 760, W / 2 + w2 / 2, 760 + h2], 28,
                            outline=(60, 180, 150, int(140 * c)), width=1)
        d = ImageDraw.Draw(img)
        text(d, (W / 2, 776), "github.com/aa398oo/newM-j-A", font(FONT_ENB, 24),
             (222, 240, 235, int(240 * c)), "mt")
        text(d, (W / 2, 856), "开发中画面，不代表最终品质", font(FONT_CN, 20),
             (110, 130, 126, int(190 * c)), "mt")
    return img


SCENES = [
    (2.8, scene_intro),
    (4.6, scene_minimal),
    (4.6, scene_fluid),
    (4.6, scene_compat),
    (4.6, scene_personal),
    (2.8, scene_outro),
]


def render_frame(t):
    acc = 0.0
    for dur, fn in SCENES:
        if t < acc + dur:
            lt = t - acc
            img = fn(lt, dur)
            if fn is not scene_outro:
                img = fade_scene(img, lt, dur, 0.36, 0.36)
            else:
                img = fade_scene(img, lt, dur, 0.36, 1.0)
            return img
        acc += dur
    return Image.new("RGB", (W, H), (0, 0, 0))


def main():
    args = sys.argv[1:]
    stills = "--stills" in args
    lo, hi = 0, FRAMES
    if "--from" in args:
        lo = int(args[args.index("--from") + 1])
    if "--to" in args:
        hi = int(args[args.index("--to") + 1])
    root = os.path.dirname(os.path.abspath(__file__))
    if stills:
        out = os.path.join(root, "stills2")
        os.makedirs(out, exist_ok=True)
        marks = [0.9, 2.2, 3.8, 6.6, 9.6, 13.6, 18.9, 20.6, 23.0]
        for t in marks:
            img = render_frame(t)
            img.convert("RGB").save(os.path.join(out, "t%04.1f.png" % t), "PNG")
            print("still", t)
        return
    out = os.path.join(root, "frames2")
    os.makedirs(out, exist_ok=True)
    for i in range(lo, hi):
        img = render_frame(i / FPS)
        img.convert("RGB").save(os.path.join(out, "%04d.jpg" % i), "JPEG", quality=92, subsampling=1)
        if i % 60 == 0:
            print("frame", i, flush=True)


if __name__ == "__main__":
    main()
