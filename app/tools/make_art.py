"""Generates NAMO TV's original launcher icon and TV banners (no third-party artwork)."""
import sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = sys.argv[1]
VIOLET, CYAN, BG1, BG2 = (139, 108, 255), (45, 212, 238), (7, 11, 22), (14, 20, 40)
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

def gradient(w, h, c1, c2, diagonal=True):
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        for x in range(w):
            t = (x + y) / (w + h - 2) if diagonal else x / (w - 1)
            px[x, y] = lerp(c1, c2, t)
    return img

def monogram(size, glyph="N"):
    s = size * 4  # supersample for smooth edges
    grad = gradient(s, s, VIOLET, CYAN).convert("RGBA")
    mask = Image.new("L", (s, s), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.3), fill=255)
    tile = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    tile.paste(grad, (0, 0), mask)
    d = ImageDraw.Draw(tile)
    w = int(s * 0.085)
    if glyph == "N":
        pts = [(s * .3, s * .72), (s * .3, s * .28), (s * .7, s * .72), (s * .7, s * .28)]
        d.line(pts, fill=(255, 255, 255, 255), width=w, joint="curve")
        for p in (pts[0], pts[-1]):
            d.ellipse([p[0] - w / 2, p[1] - w / 2, p[0] + w / 2, p[1] + w / 2], fill=(255, 255, 255, 255))
    else:  # settings glyph: ring + 8 teeth
        import math
        cx = cy = s / 2
        d.ellipse([cx - s * .2, cy - s * .2, cx + s * .2, cy + s * .2], outline=(255, 255, 255, 255), width=w)
        for k in range(8):
            a = math.radians(k * 45)
            d.line([(cx + math.cos(a) * s * .22, cy + math.sin(a) * s * .22), (cx + math.cos(a) * s * .31, cy + math.sin(a) * s * .31)],
                   fill=(255, 255, 255, 255), width=int(w * 1.3))
        d.ellipse([cx - s * .07, cy - s * .07, cx + s * .07, cy + s * .07], fill=(255, 255, 255, 255))
    return tile.resize((size, size), Image.LANCZOS)

def icon(path, size, glyph="N"):
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    m = monogram(int(size * 0.84), glyph)
    off = (size - m.width) // 2
    canvas.paste(m, (off, off), m)
    canvas.save(path)

def banner(path, title, sub, glyph="N"):
    W, H = 320, 180
    img = gradient(W, H, BG1, BG2).convert("RGBA")
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([-60, -70, 150, 120], fill=VIOLET + (120,))
    gd.ellipse([200, 60, 380, 230], fill=CYAN + (90,))
    glow = glow.filter(ImageFilter.GaussianBlur(38))
    img = Image.alpha_composite(img, glow)
    m = monogram(64, glyph)
    img.paste(m, (26, (H - 64) // 2), m)
    d = ImageDraw.Draw(img)
    f1 = ImageFont.truetype(FONT, 34)
    f2 = ImageFont.truetype(FONT.replace("-Bold", ""), 14)
    d.text((106, 58), title, font=f1, fill=(245, 247, 252, 255))
    d.text((108, 104), sub, font=f2, fill=(45, 212, 238, 255))
    img.convert("RGB").save(path)

icon(f"{OUT}/mipmap-xhdpi/ic_launcher.png", 96)
icon(f"{OUT}/mipmap-xxxhdpi/ic_launcher.png", 192)
icon(f"{OUT}/mipmap-xhdpi/ic_settings.png", 96, "S")
icon(f"{OUT}/mipmap-xxxhdpi/ic_settings.png", 192, "S")
banner(f"{OUT}/drawable-xhdpi/banner.png", "NAMO TV", "NEXT GENERATION")
banner(f"{OUT}/drawable-xhdpi/banner_settings.png", "NAMO", "SETTINGS CENTER", "S")
print("art ok")
