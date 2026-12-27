#!/usr/bin/env python3
"""高速SA・JCTナビ car-list row icons (SA/PA/JCT/IC).

Row.setImage icons for the dark Android Auto list: a rounded square in a
kind-specific colour with bold white letters, readable at the small row
image size. SA = expressway green, PA = teal, JCT = orange (junction
fork pictogram above the letters), IC = slate blue. Generated at
xxxhdpi (192px) into res/drawable-nodpi/ so one asset serves all
densities; preview sheet under preview/.
Run: python3 tools/make-row-icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
OUT = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
SIZE = 192
SS = 4
WHITE = (255, 255, 255, 255)
KINDS = {
    "sa": ("SA", (0x0B, 0x6E, 0x4F, 255)),
    "pa": ("PA", (0x0E, 0x7C, 0x86, 255)),
    "jct": ("JCT", (0xD9, 0x6C, 0x06, 255)),
    "ic": ("IC", (0x3D, 0x5A, 0x80, 255)),
}
FONT_CANDIDATES = [
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf",
]


def font(px):
    for path in FONT_CANDIDATES:
        if os.path.exists(path):
            return ImageFont.truetype(path, px)
    return ImageFont.load_default()


def draw_fork(d, cx, top, scale, width):
    """Small junction-fork pictogram centred at cx."""
    pts_stem = [(cx, top + 34 * scale), (cx, top + 16 * scale)]
    d.line(pts_stem, fill=WHITE, width=width)
    for dx in (-16, 16):
        d.line([(cx, top + 18 * scale),
                (cx + dx * scale, top + 2 * scale)],
               fill=WHITE, width=width)
    for x, y in [(cx, top + 34 * scale),
                 (cx - 16 * scale, top + 2 * scale),
                 (cx + 16 * scale, top + 2 * scale)]:
        r = width / 2
        d.ellipse([x - r, y - r, x + r, y + r], fill=WHITE)


def icon(kind):
    label, colour = KINDS[kind]
    s = SIZE * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    margin = 6 * SS
    d.rounded_rectangle([margin, margin, s - margin, s - margin],
                        radius=36 * SS, fill=colour)
    if kind == "jct":
        draw_fork(d, s // 2, 26 * SS, SS, 11 * SS)
        f = font(62 * SS)
        d.text((s / 2, 138 * SS), label, font=f, fill=WHITE, anchor="mm")
    else:
        f = font(84 * SS)
        d.text((s / 2, s / 2 + 4 * SS), label, font=f, fill=WHITE,
               anchor="mm")
    return img.resize((SIZE, SIZE), Image.LANCZOS)


def main():
    os.makedirs(OUT, exist_ok=True)
    icons = {}
    for kind in KINDS:
        icons[kind] = icon(kind)
        icons[kind].save(os.path.join(OUT, f"ic_row_{kind}.png"))
    preview_dir = os.path.join(ROOT, "preview")
    os.makedirs(preview_dir, exist_ok=True)
    sheet = Image.new("RGBA", (SIZE * 4 + 50, SIZE + 20), (32, 32, 32, 255))
    for i, kind in enumerate(KINDS):
        sheet.alpha_composite(icons[kind], (10 + i * (SIZE + 10), 10))
    sheet.save(os.path.join(preview_dir, "row-icons-preview.png"))
    print("row icons written:", ", ".join(KINDS))


if __name__ == "__main__":
    main()
