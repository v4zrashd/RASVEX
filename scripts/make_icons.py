#!/usr/bin/env python3
"""Generates RASVEX launcher icons (legacy + adaptive foreground) with PIL."""
import math
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
FONT_CANDIDATES = [
    "/data/data/com.termux/files/usr/share/fonts/TTF/DejaVuSans-Bold.ttf",
    "/system/fonts/Roboto-Bold.ttf",
    "/system/fonts/Roboto-Regular.ttf",
]
FONT_PATH = next((p for p in FONT_CANDIDATES if os.access(p, os.R_OK)), FONT_CANDIDATES[0])

BG_TOP = (20, 20, 27)
BG_BOTTOM = (8, 8, 12)
RED = (255, 30, 60)
RED_DARK = (196, 20, 46)
WHITE = (255, 255, 255)

LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
ADAPTIVE = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}


def draw_logo(size, transparent=False, scale=4):
    """Returns an RGBA image of the RASVEX R logo."""
    s = size * scale
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cx = cy = s / 2.0

    if not transparent:
        # Rounded square background with vertical gradient
        mask = Image.new("L", (s, s), 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.22), fill=255)
        grad = Image.new("RGBA", (s, s))
        gd = ImageDraw.Draw(grad)
        for y in range(s):
            t = y / max(1, s - 1)
            col = tuple(int(BG_TOP[i] * (1 - t) + BG_BOTTOM[i] * t) for i in range(3)) + (255,)
            gd.line([(0, y), (s, y)], fill=col)
        img.paste(grad, (0, 0), mask)
        d = ImageDraw.Draw(img)

    radius = s * (0.285 if transparent else 0.30)

    # Soft red glow
    glow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([cx - radius, cy - radius, cx + radius, cy + radius],
               outline=(255, 30, 60, 110), width=max(2, int(s * 0.035)))
    glow = glow.filter(ImageFilter.GaussianBlur(s * 0.02))
    img.alpha_composite(glow)
    d = ImageDraw.Draw(img)

    # Base ring (dark red)
    ring_w = max(2, int(s * 0.042))
    d.ellipse([cx - radius, cy - radius, cx + radius, cy + radius],
              outline=(255, 30, 60, 70), width=ring_w)

    # Bright rotating arc (245 degrees from top-right)
    arc_box = [cx - radius, cy - radius, cx + radius, cy + radius]
    d.arc(arc_box, start=-35, end=210, fill=RED + (255,), width=ring_w)
    # Round caps
    cap_r = ring_w / 2.0
    for ang in (-35, 210):
        px = cx + radius * math.cos(math.radians(ang))
        py = cy + radius * math.sin(math.radians(ang))
        d.ellipse([px - cap_r, py - cap_r, px + cap_r, py + cap_r], fill=RED + (255,))

    # Bold white R
    font_size = int(s * (0.36 if transparent else 0.38))
    font = ImageFont.truetype(FONT_PATH, font_size)
    bbox = d.textbbox((0, 0), "R", font=font)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    tx = cx - tw / 2 - bbox[0]
    ty = cy - th / 2 - bbox[1] - s * 0.005
    # subtle shadow for depth
    d.text((tx + s * 0.012, ty + s * 0.014), "R", font=font, fill=(0, 0, 0, 120))
    d.text((tx, ty), "R", font=font, fill=WHITE + (255,))

    # Red accent dot
    dot_r = s * (0.032 if transparent else 0.038)
    dx = cx + radius * 0.70
    dy = cy - radius * 0.70
    d.ellipse([dx - dot_r, dy - dot_r, dx + dot_r, dy + dot_r], fill=RED + (255,))

    return img.resize((size, size), Image.LANCZOS)


def main():
    for density, px in LEGACY.items():
        folder = os.path.join(RES, "mipmap-" + density)
        os.makedirs(folder, exist_ok=True)
        icon = draw_logo(px)
        icon.save(os.path.join(folder, "ic_launcher.png"))

    for density, px in ADAPTIVE.items():
        folder = os.path.join(RES, "mipmap-" + density)
        os.makedirs(folder, exist_ok=True)
        fg = draw_logo(px, transparent=True)
        fg.save(os.path.join(folder, "ic_launcher_foreground.png"))

    anydpi = os.path.join(RES, "mipmap-anydpi-v26")
    os.makedirs(anydpi, exist_ok=True)
    adaptive_xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
'''
    with open(os.path.join(anydpi, "ic_launcher.xml"), "w") as f:
        f.write(adaptive_xml)
    print("icons generated")


if __name__ == "__main__":
    main()
