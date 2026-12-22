#!/usr/bin/env python3
"""高速SA・JCTナビ launcher icons: white junction fork on expressway green.

Matches the adaptive-icon vector foreground. All ink (including stroke
half-width 3.5) stays inside the central safe circle (radius 33 of the
108 canvas); farthest centerline point is the stem base (54,78),
24 units from center, +3.5 stroke = 27.5 < 33. Generates legacy mipmap
PNGs and a masked preview (circle + squircle) under preview/.
Run: python3 tools/make-icons.py
"""
import math
import os
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
RES = os.path.join(ROOT, "app/src/main/res")
GREEN = (0x0B, 0x6E, 0x4F, 255)
WHITE = (255, 255, 255, 255)
SS = 8


def cubic(p0, p1, p2, p3, n=32):
    pts = []
    for i in range(n + 1):
        t = i / n
        x = ((1-t)**3*p0[0] + 3*(1-t)**2*t*p1[0]
             + 3*(1-t)*t*t*p2[0] + t**3*p3[0])
        y = ((1-t)**3*p0[1] + 3*(1-t)**2*t*p1[1]
             + 3*(1-t)*t*t*p2[1] + t**3*p3[1])
        pts.append((x, y))
    return pts


def centerlines():
    return [
        [(54, 78), (54, 56)],
        cubic((54, 58), (54, 46), (44, 40), (38, 32)),
        cubic((54, 58), (54, 46), (64, 40), (70, 32)),
    ]


def draw_fork(size):
    img = Image.new("RGBA", (size * SS, size * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    s = size * SS / 108.0
    width = max(1, round(7 * s))
    for line in centerlines():
        pts = [(x * s, y * s) for x, y in line]
        d.line(pts, fill=WHITE, width=width, joint="curve")
        for x, y in (pts[0], pts[-1]):  # round caps
            r = width / 2
            d.ellipse([x - r, y - r, x + r, y + r], fill=WHITE)
    return img.resize((size, size), Image.LANCZOS)


def legacy(size):
    img = Image.new("RGBA", (size, size), GREEN)
    img.alpha_composite(draw_fork(size))
    return img


def masked(size, shape):
    img = legacy(size)
    mask = Image.new("L", (size * SS, size * SS), 0)
    md = ImageDraw.Draw(mask)
    if shape == "circle":
        md.ellipse([0, 0, size * SS, size * SS], fill=255)
    else:
        md.rounded_rectangle([0, 0, size * SS, size * SS],
                             radius=size * SS * 0.28, fill=255)
    mask = mask.resize((size, size), Image.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def main():
    farthest = max(math.hypot(x - 54, y - 54)
                   for line in centerlines() for x, y in line)
    assert farthest + 3.5 < 33, farthest
    for density, size in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96),
                          ("xxhdpi", 144), ("xxxhdpi", 192)]:
        folder = os.path.join(RES, f"mipmap-{density}")
        os.makedirs(folder, exist_ok=True)
        legacy(size).save(os.path.join(folder, "ic_launcher.png"))
        masked(size, "circle").save(os.path.join(folder, "ic_launcher_round.png"))
    preview_dir = os.path.join(ROOT, "preview")
    os.makedirs(preview_dir, exist_ok=True)
    preview = Image.new("RGBA", (432 + 24, 216), (220, 220, 220, 255))
    preview.alpha_composite(masked(216, "circle"), (0, 0))
    preview.alpha_composite(masked(216, "squircle"), (240, 0))
    preview.save(os.path.join(preview_dir, "icon-mask-preview.png"))
    print(f"icons written; farthest ink from center = {farthest + 3.5:.1f}/108 "
          f"(safe radius 33)")


if __name__ == "__main__":
    main()
