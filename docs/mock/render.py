# -*- coding: utf-8 -*-
import json, os, ssl, urllib.request, math
from PIL import Image, ImageDraw, ImageFont, ImageFilter

BASE = r"X:\android\build\mock"
CA = r"X:\android\build\merged-ca.pem"
ctx = ssl.create_default_context(cafile=CA)

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "newM-j-A/0.1 (launcher)"})
    return urllib.request.urlopen(req, timeout=25, context=ctx).read()

def getjson(url):
    return json.loads(get(url).decode("utf-8"))

hits = json.loads(open(os.path.join(BASE, "hits.json"), encoding="utf-8").read())
proj = getjson("https://api.modrinth.com/v2/project/sodium")
try:
    team = getjson("https://api.modrinth.com/v2/team/%s/members" % proj["team"])
    author = team[0]["user"].get("name") or team[0]["user"]["username"]
except Exception as e:
    author = hits[1]["author"]
vers = getjson('https://api.modrinth.com/v2/project/sodium/version?game_versions=%5B%221.20.1%22%5D&loaders=%5B%22fabric%22%5D')
print("author", author, "versions", len(vers), "gallery", len(proj.get("gallery") or []))
gal = None
if proj.get("gallery"):
    try:
        gb = get(proj["gallery"][0]["url"])
        open(os.path.join(BASE, "gallery0.webp"), "wb").write(gb)
        gal = Image.open(os.path.join(BASE, "gallery0.webp")).convert("RGB")
    except Exception as e:
        print("gal fail", e)

W, H = 2712, 1220
FONT = r"C:\Windows\Fonts\msyh.ttc"
FONTB = r"C:\Windows\Fonts\msyhbd.ttc"
def f(size, bold=False):
    return ImageFont.truetype(FONTB if bold else FONT, size)

BLUE = (30, 94, 255)
GREEN = (34, 211, 166)
INK = (23, 28, 36)
SUB = (91, 100, 114)
MUT = (138, 148, 162)
BG = (255, 255, 255)
RAIL = (246, 248, 251)
BORDER = (227, 234, 245)
SOFT = (232, 240, 255)

def txt(d, xy, s, font, fill=INK, anchor="la"):
    d.text(xy, s, font=font, fill=fill, anchor=anchor)

def pill(d, box, r, fill, outline=None, w=1):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=w)

def icon_img(name, size):
    p = os.path.join(BASE, "icon-%s.webp" % name)
    if not os.path.exists(p):
        im = Image.new("RGB", (size, size), SOFT)
        d = ImageDraw.Draw(im)
        d.text((size//2, size//2), "?", font=f(int(size*0.5), True), fill=MUT, anchor="mm")
        return im
    im = Image.open(p).convert("RGB")
    return im.resize((size, size), Image.LANCZOS)

def rounded(im, size, radius):
    im = im.resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size-1, size-1), radius=radius, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(im, (0, 0), mask)
    return out

def iso_block(d, cx, cy, size, top=(124, 197, 118), left=(150, 104, 74), right=(122, 81, 56)):
    h = size * 0.58
    d.polygon([(cx, cy - h), (cx + size/2, cy - h/2), (cx, cy), (cx - size/2, cy - h/2)], fill=top)
    d.polygon([(cx - size/2, cy - h/2), (cx, cy), (cx, cy + h/2), (cx - size/2, cy)], fill=left)
    d.polygon([(cx + size/2, cy - h/2), (cx, cy), (cx, cy + h/2), (cx + size/2, cy)], fill=right)

def rail(d, active="downloads"):
    d.rectangle((0, 0, 259, H), fill=RAIL)
    items = [("launch", "启动"), ("downloads", "下载"), ("settings", "设置"), ("personalize", "个性化"), ("more", "更多")]
    y = 150
    for key, label in items:
        on = key == active
        cx = 130
        if on:
            d.rounded_rectangle((6, y - 46, 16, y + 46), radius=5, fill=BLUE)
        col = BLUE if on else (128, 138, 152)
        if key == "launch":
            d.polygon([(cx - 12, y - 34), (cx + 16, y - 20), (cx - 12, y - 6)], fill=col)
        elif key == "downloads":
            d.line([(cx, y - 36), (cx, y - 10)], fill=col, width=8)
            d.line([(cx, y - 10), (cx - 12, y - 22)], fill=col, width=8)
            d.line([(cx, y - 10), (cx + 12, y - 22)], fill=col, width=8)
            d.line([(cx - 16, y - 2), (cx + 16, y - 2)], fill=col, width=8)
        elif key == "settings":
            d.ellipse((cx - 16, y - 32, cx + 16, y - 0), outline=col, width=7)
            d.ellipse((cx - 5, y - 21, cx + 5, y - 11), fill=col)
        elif key == "personalize":
            d.ellipse((cx - 14, y - 30, cx + 14, y - 2), outline=col, width=7)
            d.ellipse((cx - 5, y - 21, cx + 5, y - 11), fill=col)
        else:
            for k in range(3):
                d.ellipse((cx - 20 + k*16, y - 20, cx - 8 + k*16, y - 8), fill=col)
        txt(d, (130, y + 62), label, f(30, on), BLUE if on else SUB, "mm")
        y += 190
    txt(d, (130, H - 46), "v0.1.0-alpha", f(22), (168, 176, 188), "mm")

def header(d, title, right=None):
    txt(d, (324, 112), title, f(72, True), INK, "lm")
    if right:
        txt(d, (2648, 114), right, f(34), GREEN, "rm")

def chips(d, labels, y, active=0):
    x = 324
    for i, s in enumerate(labels):
        w = d.textlength(s, font=f(32, i == active)) + 76
        if i == active:
            d.rounded_rectangle((x, y, x + w, y + 70), radius=35, fill=BLUE)
            txt(d, (x + w/2, y + 36), s, f(32, True), (255, 255, 255), "mm")
        else:
            d.rounded_rectangle((x, y, x + w, y + 70), radius=35, fill=(244, 247, 252))
            txt(d, (x + w/2, y + 36), s, f(32), SUB, "mm")
        x += w + 16

def card(d, x, y, w, h, hit):
    d.rounded_rectangle((x + 2, y + 5, x + w, y + h + 5), radius=40, fill=(246, 249, 254))
    d.rounded_rectangle((x, y, x + w, y + h), radius=40, fill=(255, 255, 255), outline=BORDER, width=2)
    ic = rounded(icon_img(hit["slug"], 156), 156, 34)
    d._image.paste(ic, (int(x + 40), int(y + (h - 156) / 2)), ic)
    tx = x + 40 + 156 + 36
    tw = d.textlength(hit["title"], font=f(46, True))
    txt(d, (tx, y + 28), hit["title"], f(46, True), INK)
    if hit["slug"] == "sodium":
        bx = tx + tw + 18
        d.rounded_rectangle((bx, y + 26, bx + 96, y + 74), radius=24, fill=SOFT)
        txt(d, (bx + 48, y + 50), "已装", f(28), BLUE, "mm")
    txt(d, (tx, y + 88), "by " + hit["author"], f(28), MUT)
    # 描述一行，按剩余宽度截断
    limit = w - (tx - x) - 40 - 330
    desc = hit["description"]
    fnt = f(30)
    while d.textlength(desc, font=fnt) > limit and len(desc) > 4:
        desc = desc[:-2]
    txt(d, (tx, y + 136), desc, fnt, SUB)
    # meta：下载量 / 更新时间 / 分类
    cats = [c for c in hit.get("display_categories") or hit.get("categories") or []][:2]
    cat_txt = " · ".join(c.upper() if c in ("fabric", "forge", "quilt", "neoforge") else {"optimization": "性能优化", "library": "前置库", "utility": "实用", "decoration": "装饰"}.get(c, c) for c in cats)
    meta = "↓ %s     %s     %s" % (fmt_dl(hit["downloads"]), rel(hit["date_modified"]), cat_txt)
    txt(d, (tx, y + 184), meta, f(25), MUT)
    # 右侧安装按钮
    bx0 = x + w - 40 - 138
    d.rounded_rectangle((bx0, y + h/2 - 29, bx0 + 138, y + h/2 + 29), radius=29, fill=(232, 248, 243))
    txt(d, (bx0 + 69, y + h/2), "安装", f(30, True), (10, 122, 96), "mm")

def fmt_dl(n):
    if n >= 100000000:
        return "%.1f 亿" % (n / 100000000)
    if n >= 10000:
        return "%.1f 万" % (n / 10000)
    return str(n)

def rel(iso):
    import datetime
    try:
        t = datetime.datetime.fromisoformat(iso.replace("Z", "+00:00"))
        now = datetime.datetime.now(datetime.timezone.utc)
        days = (now - t).days
    except Exception:
        return iso[:10]
    if days <= 0:
        return "今天"
    if days == 1:
        return "昨天"
    if days < 30:
        return "%d 天前" % days
    if days < 365:
        return "%d 个月前" % (days // 30)
    return "%d 年前" % (days // 365)

def wrap(d, text, font, maxw):
    out, line = [], ""
    for word in text.split(" "):
        cand = word if not line else line + " " + word
        if d.textlength(cand, font=font) > maxw and line:
            out.append(line)
            line = word
        else:
            line = cand
    if line:
        out.append(line)
    return out

# ---------- 列表页 ----------
img = Image.new("RGB", (W, H), BG)
d = ImageDraw.Draw(img)
d._image = img
rail(d)
header(d, "下载", "刷新")
# 目标行
d.rounded_rectangle((324, 150, 760, 214), radius=32, fill=(243, 247, 253))
txt(d, (352, 182), "1.20.1 · Fabric", f(30, True), BLUE, "lm")
d.polygon([(714, 174), (734, 174), (724, 188)], fill=BLUE)
chips(d, ["版本", "模组", "光影", "材质", "地图"], 244, 1)
# 搜索框
d.rounded_rectangle((324, 350, 1244, 446), radius=48, fill=(250, 251, 253), outline=BORDER, width=2)
d.ellipse((356, 382, 384, 410), outline=MUT, width=5)
d.line([(382, 408), (398, 424)], fill=MUT, width=5)
txt(d, (424, 398), "搜索模组…", f(32), (160, 168, 180), "lm")
txt(d, (2648, 398), "目标 1.20.1 · Fabric  ·  共 18,419 条  ·  已装 2", f(28), MUT, "rm")
# 卡片
ys = 486
order = [hits[1], hits[0], hits[2], hits[4], hits[5]]
for i, hit in enumerate(order):
    cy = ys + i * 232
    if cy > H - 40:
        break
    card(d, 324, cy, 2324, 214, hit)

img.save(os.path.join(BASE, "ui-list.png"), quality=95)
print("list ok")

# ---------- 详情页 ----------
img2 = Image.new("RGB", (W, H), BG)
d2 = ImageDraw.Draw(img2)
d2._image = img2
rail(d2)
# 顶栏
d2.line([(366, 66), (336, 96)], fill=INK, width=7)
d2.line([(336, 96), (366, 126)], fill=INK, width=7)
txt(d2, (400, 96), "Sodium", f(66, True), INK, "lm")
d2.rounded_rectangle((2280, 58, 2648, 136), radius=39, fill=GREEN)
txt(d2, (2464, 97), "安装最新版", f(32, True), (7, 60, 48), "mm")
# 左栏
LX = 324
ic = rounded(icon_img("sodium", 220), 220, 44)
img2.paste(ic, (LX, 190), ic)
TX = LX + 220 + 44
txt(d2, (TX, 214), "Sodium", f(76, True), INK)
txt(d2, (TX, 306), "by " + author + "   ·   LGPL-3.0", f(32), MUT)
cx = TX
for s, on in [("性能优化", 1), ("Fabric", 0), ("1.20.1+", 0), ("客户端", 0)]:
    w = d2.textlength(s, font=f(28)) + 54
    d2.rounded_rectangle((cx, 356, cx + w, 412), radius=28, fill=SOFT if on else (244, 247, 252))
    txt(d2, (cx + w/2, 384), s, f(28, on), BLUE if on else SUB, "mm")
    cx += w + 14
stats = [("下载", "2.6 亿"), ("关注", "3.2 万"), ("更新", "7 天前"), ("许可", "LGPL-3.0")]
sx = LX
for i, (k, v) in enumerate(stats):
    d2.rounded_rectangle((sx, 450, sx + 330, 566), radius=30, fill=(248, 250, 253))
    txt(d2, (sx + 28, 482), k, f(26), MUT)
    txt(d2, (sx + 28, 526), v, f(36, True), INK)
    sx += 346
# 截图
txt(d2, (LX, 620), "截图", f(34, True), INK)
gx = LX
for i in range(3):
    if gal is not None:
        g = gal.copy()
        ratio = 350 / g.width
        g = g.resize((350, int(g.height * ratio)), Image.LANCZOS)
        g = g.crop((0, 0, 350, min(g.height, 197)))
        im2 = Image.new("RGB", (350, 197), (30, 34, 40))
        im2.paste(g, (0, 0))
        im2 = im2.convert("RGBA")
        mask = Image.new("L", (350, 197), 0)
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, 349, 196), radius=24, fill=255)
        img2.paste(im2, (gx, 672), mask)
    gx += 372
# 正文
body = "Sodium is a modern rendering engine for Minecraft which greatly improves performance " \
       "and fixes many graphical issues. It focuses on compatibility and stability, so it works " \
       "with almost every mod and shader pack. 帧率提升明显，同时修复了区块渲染的图形问题。"
yt = 900
for line in wrap(d2, body, f(30), 1400)[:4]:
    txt(d2, (LX, yt), line, f(30), SUB)
    yt += 50
# 右栏
RX = 1836
txt(d2, (RX, 200), "可用版本", f(32, True), INK)
txt(d2, (2648, 204), "1.20.1 · Fabric", f(24), MUT, "ra")
yy = 262
for v in vers[:6]:
    d2.rounded_rectangle((RX, yy, 2648, yy + 128), radius=26, fill=(251, 252, 254), outline=(238, 242, 248), width=2)
    iso_block(d2, RX + 52, yy + 64, 46)
    txt(d2, (RX + 96, yy + 24), v["version_number"], f(30, True), INK)
    dt = v["date_published"][:10].replace("-", "/")
    txt(d2, (RX + 96, yy + 72), dt + "   " + (v.get("name") or ""), f(24), MUT)
    if v is vers[0]:
        txt(d2, (2648 - 26, yy + 34), "最新", f(22), GREEN, "ra")
    yy += 144

img2.save(os.path.join(BASE, "ui-detail.png"), quality=95)
print("detail ok")