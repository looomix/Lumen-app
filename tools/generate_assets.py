#!/usr/bin/env python3
"""Generate Lumen launcher icons (adaptive PNGs + assets/lumen-logo.png).

Usage: python tools/generate_assets.py

Requires Pillow. The gradient rounded-square icon with the white "L" and four-point star is the
project logo; keep it unchanged when regenerating.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
ASSETS = ROOT / "assets"
ASSETS.mkdir(exist_ok=True)

C1 = (108, 140, 255)
C2 = (139, 92, 246)
C3 = (34, 211, 238)


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def gradient(size, stops):
    w, h = size
    img = Image.new("RGB", size)
    px = img.load()
    for y in range(h):
        for x in range(w):
            t = ((x / max(1, w - 1)) + (y / max(1, h - 1))) / 2
            seg = t * (len(stops) - 1)
            i = min(int(seg), len(stops) - 2)
            px[x, y] = mix(stops[i], stops[i + 1], seg - i)
    return img


def mark_points(size, scale=1.0):
    """Map the logo paths defined in a 108-unit viewport to pixel coordinates."""
    s = size / 108.0

    def p(x, y):
        x = 54 + (x - 54) * 0.62 * scale
        y = 54 + (y - 54) * 0.62 * scale
        return (x * s, y * s)

    letter_l = [p(28, 24), p(39, 24), p(39, 64), p(72, 64), p(72, 75), p(28, 75)]
    spark = [p(56, 18), p(58.6, 25.4), p(66, 28), p(58.6, 30.6),
             p(56, 38), p(53.4, 30.6), p(46, 28), p(53.4, 25.4)]
    small = [(x * 0.78 + size * 0.11, y * 0.78 + size * 0.11) for x, y in spark]
    return letter_l, spark, small


def launcher_icon(size, round_icon=False):
    bg = gradient((size, size), [C1, C2, C3])
    mask = Image.new("L", (size, size), 0)
    md = ImageDraw.Draw(mask)
    if round_icon:
        md.ellipse([0, 0, size - 1, size - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * 0.22), fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    d = ImageDraw.Draw(out)
    letter_l, spark, small = mark_points(size)
    d.polygon(letter_l, fill=(255, 255, 255, 255))
    d.polygon(spark, fill=(255, 255, 255, 255))
    d.polygon(small, fill=(255, 255, 255, 210))
    return out


def generate_icons():
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, s in sizes.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        launcher_icon(s).save(folder / "ic_launcher.png")
        launcher_icon(s, True).save(folder / "ic_launcher_round.png")
    launcher_icon(512).save(ASSETS / "lumen-logo.png")
    print("icons ok")


if __name__ == "__main__":
    generate_icons()