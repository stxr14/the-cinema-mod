"""Generates The Cinema Mod's pixel art: block textures, the remote's icon atlas and the logo.

Run from the project folder:  python tools/make_art.py
"""
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
TEX = ROOT / "src/main/resources/assets/cinema/textures"
ART = ROOT / "art"


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def jitter(c, rnd, amount=3):
    d = rnd.randint(-amount, amount)
    return tuple(max(0, min(255, v + d)) for v in c[:3]) + (c[3],)


# ---------------------------------------------------------------- block textures (16 x 16)

def block_textures():
    rnd = random.Random(26)
    edge, body, light, screen, glare = hexc("#18181c"), hexc("#25252b"), hexc("#34343d"), hexc("#0a0b0f"), hexc("#15171f")

    front = Image.new("RGBA", (16, 16))
    p = front.load()
    for y in range(16):
        for x in range(16):
            c = body
            if x in (0, 15) or y in (0, 15):
                c = edge
            elif y == 1 or x == 1:
                c = light  # top-left bevel catches the light
            elif 2 <= x <= 13 and 2 <= y <= 13:
                c = screen
                if 0 <= (x + y) - 6 <= 2 and y < 10:
                    c = glare  # a soft reflection across the glass
            p[x, y] = jitter(c, rnd, 2)
    p[12, 14] = hexc("#e0453a")  # standby light
    p[13, 14] = hexc("#7a1f1a")
    front.save(TEX / "block/tv_front.png")

    side = Image.new("RGBA", (16, 16))
    p = side.load()
    for y in range(16):
        for x in range(16):
            c = edge if x in (0, 15) or y in (0, 15) else body
            if y == 1 and 0 < x < 15:
                c = light
            p[x, y] = jitter(c, rnd)
    side.save(TEX / "block/tv_side.png")

    top = Image.new("RGBA", (16, 16))
    p = top.load()
    for y in range(16):
        for x in range(16):
            c = edge if x in (0, 15) or y in (0, 15) else body
            if 3 <= x <= 12 and y in (4, 6, 8, 10, 12):
                c = hexc("#141418")  # vents
            p[x, y] = jitter(c, rnd)
    top.save(TEX / "block/tv_top.png")

    back = Image.new("RGBA", (16, 16))
    p = back.load()
    for y in range(16):
        for x in range(16):
            c = edge if x in (0, 15) or y in (0, 15) else hexc("#202025")
            if 3 <= x <= 12 and 3 <= y <= 9 and (x + y) % 2 == 0:
                c = hexc("#121215")  # speaker grill
            p[x, y] = jitter(c, rnd)
    for x in (6, 7, 8, 9):
        p[x, 12] = hexc("#0c0c0e")
    p[7, 12] = hexc("#f5b841")  # a little gold port
    back.save(TEX / "block/tv_back.png")

    Image.new("RGBA", (16, 16), (255, 255, 255, 255)).save(TEX / "misc/white.png")


# ---------------------------------------------------------------- icons (white line icons, 32 px cells)

ICONS = ["home", "search", "subs", "liked", "later", "history", "queue", "play",
         "pause", "stop", "next", "volume", "mute", "autoplay", "plus", "user",
         "close", "tv", "check", "download", "gear", "refresh"]
CELL, BIG = 32, 128  # drawn 4x larger, then scaled down for smooth edges


def icon(name):
    img = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    W, w = (255, 255, 255, 255), 11

    def line(*pts):
        d.line(pts, fill=W, width=w, joint="curve")
        for q in (pts[0], pts[-1]):
            d.ellipse((q[0] - w / 2, q[1] - w / 2, q[0] + w / 2, q[1] + w / 2), fill=W)

    def ring(cx, cy, r):
        d.ellipse((cx - r, cy - r, cx + r, cy + r), outline=W, width=w)

    if name == "home":
        line((20, 62), (64, 22), (108, 62))
        line((34, 52), (34, 104), (94, 104), (94, 52))
        line((56, 104), (56, 76), (72, 76), (72, 104))
    elif name == "search":
        ring(54, 54, 30)
        line((76, 76), (106, 106))
    elif name == "subs":
        d.rounded_rectangle((18, 34, 110, 100), radius=14, outline=W, width=w)
        line((34, 22), (94, 22))
        d.polygon([(56, 52), (56, 84), (82, 68)], fill=W)
    elif name == "liked":
        d.polygon([(64, 106), (20, 62), (20, 40), (38, 24), (56, 26), (64, 38), (72, 26), (90, 24), (108, 40), (108, 62)], fill=W)
    elif name == "later":
        ring(64, 64, 42)
        line((64, 40), (64, 64), (82, 76))
    elif name == "history":
        d.arc((22, 22, 106, 106), start=200, end=520, fill=W, width=w)
        line((22, 46), (26, 66), (46, 60))
        line((64, 42), (64, 64), (80, 76))
    elif name == "queue":
        for y in (34, 64, 94):
            line((44, y), (106, y))
            d.ellipse((18, y - 7, 32, y + 7), fill=W)
    elif name == "play":
        d.polygon([(38, 22), (38, 106), (106, 64)], fill=W)
    elif name == "pause":
        d.rounded_rectangle((30, 22, 54, 106), radius=6, fill=W)
        d.rounded_rectangle((74, 22, 98, 106), radius=6, fill=W)
    elif name == "stop":
        d.rounded_rectangle((28, 28, 100, 100), radius=12, fill=W)
    elif name == "next":
        d.polygon([(24, 24), (24, 104), (84, 64)], fill=W)
        d.rounded_rectangle((88, 24, 104, 104), radius=5, fill=W)
    elif name in ("volume", "mute"):
        d.polygon([(18, 48), (40, 48), (66, 24), (66, 104), (40, 80), (18, 80)], fill=W)
        if name == "volume":
            d.arc((52, 36, 96, 92), start=-50, end=50, fill=W, width=w)
            d.arc((50, 18, 118, 110), start=-50, end=50, fill=W, width=w)
        else:
            line((82, 48), (110, 80))
            line((110, 48), (82, 80))
    elif name == "autoplay":
        d.arc((22, 30, 106, 98), start=200, end=340, fill=W, width=w)
        d.polygon([(96, 30), (112, 52), (86, 56)], fill=W)
        d.arc((22, 30, 106, 98), start=20, end=160, fill=W, width=w)
        d.polygon([(32, 98), (16, 76), (42, 72)], fill=W)
    elif name == "plus":
        line((64, 26), (64, 102))
        line((26, 64), (102, 64))
    elif name == "user":
        ring(64, 44, 22)
        d.arc((22, 76, 106, 150), start=180, end=360, fill=W, width=w)
    elif name == "close":
        line((32, 32), (96, 96))
        line((96, 32), (32, 96))
    elif name == "tv":
        d.rounded_rectangle((14, 30, 114, 96), radius=10, outline=W, width=w)
        line((44, 112), (84, 112))
        line((48, 12), (64, 28), (80, 12))
    elif name == "check":
        line((24, 66), (52, 94), (104, 34))
    elif name == "gear":
        for k in range(8):  # eight teeth round a ring
            a = k * math.pi / 4
            cx, cy = 64 + math.cos(a) * 44, 64 + math.sin(a) * 44
            d.polygon([(cx + math.cos(a + s) * 12 - math.cos(a) * 10, cy + math.sin(a + s) * 12 - math.sin(a) * 10)
                       for s in (-math.pi / 2, math.pi / 2)] +
                      [(cx + math.cos(a + s) * 9 + math.cos(a) * 6, cy + math.sin(a + s) * 9 + math.sin(a) * 6)
                       for s in (math.pi / 2, -math.pi / 2)], fill=W)
        d.ellipse((24, 24, 104, 104), fill=W)
        d.ellipse((48, 48, 80, 80), fill=(0, 0, 0, 0))
    elif name == "refresh":
        d.arc((24, 24, 104, 104), start=-60, end=250, fill=W, width=w)
        d.polygon([(100, 14), (106, 50), (72, 42)], fill=W)
    elif name == "download":
        line((64, 18), (64, 82))
        line((38, 58), (64, 84), (90, 58))
        line((22, 108), (106, 108))
    return img.resize((CELL, CELL), Image.LANCZOS)


def icon_atlas():
    cols = 8
    rows = math.ceil(len(ICONS) / cols)
    atlas = Image.new("RGBA", (cols * CELL, rows * CELL), (0, 0, 0, 0))
    for i, name in enumerate(ICONS):
        atlas.paste(icon(name), ((i % cols) * CELL, (i // cols) * CELL))
    atlas.save(TEX / "gui/icons.png")


# ---------------------------------------------------------------- logo (32 x 32 pixel art)

def logo():
    S = 32
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    p = img.load()

    def px(x, y, c):
        if 0 <= x < S and 0 <= y < S:
            p[x, y] = hexc(c) if isinstance(c, str) else c

    # rounded dark tile
    for y in range(S):
        for x in range(S):
            corner = (x in (0, S - 1) and y in (0, 1, S - 2, S - 1)) or (y in (0, S - 1) and x in (0, 1, S - 2, S - 1))
            if corner:
                continue
            t = y / (S - 1)
            base = (int(28 - 14 * t), int(12 - 5 * t), int(24 - 10 * t), 255)
            p[x, y] = base
    for x in range(2, S - 2):
        px(x, 0, "#0a050a")
        px(x, S - 1, "#0a050a")
    for y in range(2, S - 2):
        px(0, y, "#0a050a")
        px(S - 1, y, "#0a050a")

    # marquee: a gold sign with bulbs
    for x in range(3, 29):
        for y in range(2, 7):
            px(x, y, "#f5b841" if y in (3, 4, 5) else "#c48a1d")
    for x in range(4, 28):
        px(x, 3, "#fff1c2" if x % 2 == 0 else "#f5b841")
        px(x, 5, "#fff1c2" if x % 2 == 1 else "#f5b841")
    for x in range(8, 24):
        px(x, 4, "#7a1218")  # the sign's dark middle strip
    for x in (9, 11, 13, 15, 17, 19, 21):
        px(x, 4, "#f5b841")  # letters, suggested
    px(3, 2, "#8a5f14")
    px(28, 2, "#8a5f14")

    # screen: projector light, brightest in the middle
    x0, x1, y0, y1 = 9, 22, 9, 23
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            d = math.hypot((x - cx) / 7.5, (y - cy) / 7.5)
            k = max(0.0, 1 - d)
            r = int(70 + 170 * k)
            g = int(110 + 140 * k)
            b = int(190 + 65 * k)
            p[x, y] = (min(255, r), min(255, g), min(255, b), 255)
    for x in range(x0 - 1, x1 + 2):
        px(x, y0 - 1, "#0c0c10")
        px(x, y1 + 1, "#0c0c10")
    # play triangle
    for col in range(0, 6):
        top, bot = 12 + col, 20 - col
        for y in range(top, bot + 1):
            px(14 + col, y, "#b3202a")
    for col in range(0, 6):
        px(14 + col, 12 + col, "#d9343b")

    # curtains, red velvet with folds
    def curtain(xa, xb, flip):
        for y in range(7, 29):
            for x in range(xa, xb + 1):
                i = (x - xa) if not flip else (xb - x)
                fold = i % 3
                c = ["#9e1b24", "#c9303a", "#6e1016"][fold]
                # the curtain is tied back: narrower in the middle
                inner = (xb - x) if not flip else (x - xa)
                if 14 <= y <= 18 and inner < 2:
                    continue
                px(x, y, c)
        tie_y = 16
        for x in range(xa, xb + 1):
            px(x, tie_y, "#f5b841")

    curtain(3, 8, False)
    curtain(23, 28, True)
    # valance across the top
    for x in range(3, 29):
        px(x, 7, "#7a1218")
        px(x, 8, "#9e1b24" if x % 4 else "#c9303a")
    for x in range(3, 29, 4):
        px(x + 1, 9, "#9e1b24")
        px(x + 2, 9, "#9e1b24")

    # seats: heads watching
    for x in range(3, 29):
        px(x, 28, "#2b1520")
        px(x, 29, "#1c0e15")
    for hx in (5, 9, 13, 18, 22, 26):
        px(hx, 26, "#3a2030")
        px(hx + 1, 26, "#3a2030")
        px(hx, 27, "#3a2030")
        px(hx + 1, 27, "#3a2030")
        px(hx, 25, "#2f1826")
        px(hx + 1, 25, "#2f1826")
    return img


def main():
    (TEX / "block").mkdir(parents=True, exist_ok=True)
    (TEX / "misc").mkdir(parents=True, exist_ok=True)
    (TEX / "gui").mkdir(parents=True, exist_ok=True)
    ART.mkdir(exist_ok=True)
    block_textures()
    icon_atlas()
    lg = logo()
    lg.save(ART / "logo-32.png")
    lg.resize((128, 128), Image.NEAREST).save(ROOT / "src/main/resources/assets/cinema/icon.png")
    lg.resize((512, 512), Image.NEAREST).save(ART / "logo-512.png")
    lg.resize((256, 256), Image.NEAREST).save(ART / "logo-256.png")
    print("ok")


if __name__ == "__main__":
    import sys
    if sys.argv[1:] == ["icons"]:
        icon_atlas()  # only the remote's icons
    else:
        main()
