#!/usr/bin/env python3
"""Experiment 3 (OCR) test material: "Reed Test Pictures TEST 51", a made-up EPUB whose pictures hold known text.

    tools/experiment-3/.venv/bin/python -I tools/make-test-ocr-book.py [OUT_DIR]     (default testdata/ocr-51)

Writes into OUT_DIR (git-ignored):
  - "Reed Test Pictures TEST 51.epub"  15 pictures (none with alt text), one short chapter each (the three notes share one)
  - pictures/<id>.jpg|png              the same pictures, for the OCR engines
  - key.json                           per picture: every line's text, box, word boxes, reading order, and whether the
                                       narrator reads it; captions too (a narrator may read a caption)
  - narration.json                     what the narrator says, in order: chapter text, read picture lines, read captions
  - chapters.json                      what Reed knows: each chapter's text, and where each picture and its caption are

Everything is made up here; the fonts are OFL only (Reed's bundled Literata / Fraunces / Manrope / IBM Plex Mono and the
ones in tools/experiment-3/fonts/). Deterministic (fixed random seeds), so the same files come out every time.
Boxes are [x0, y0, x1, y1] in the picture's pixels; after a rotation or perspective they're the box around the turned
word. Numbers the narrator reads are spelled out (so the speech side never has to guess how a number is said).
"""
import json
import math
import os
import random
import sys
import uuid
import zipfile
from html import escape

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APPFONT = os.path.join(ROOT, "app/src/main/res/font")
EXTRA = os.path.join(ROOT, "tools/experiment-3/fonts")
TITLE = "Reed Test Pictures TEST 51"


def font(name, size, wght=None):
    paths = {
        "literata": f"{APPFONT}/literata.ttf", "literata-italic": f"{APPFONT}/literata_italic.ttf",
        "fraunces": f"{APPFONT}/fraunces.ttf", "manrope": f"{APPFONT}/manrope.ttf",
        "plexmono": f"{APPFONT}/ibm_plex_mono_regular.ttf",
        "courier": f"{EXTRA}/courierprime/CourierPrime-Regular.ttf", "caveat": f"{EXTRA}/caveat/Caveat[wght].ttf",
        "indie": f"{EXTRA}/indieflower/IndieFlower-Regular.ttf", "patrick": f"{EXTRA}/patrickhand/PatrickHand-Regular.ttf",
        "dancing": f"{EXTRA}/dancingscript/DancingScript[wght].ttf",
        "oldstd": f"{EXTRA}/oldstandardtt/OldStandard-Regular.ttf",
        "playfair": f"{EXTRA}/playfairdisplay/PlayfairDisplay[wght].ttf", "bebas": f"{EXTRA}/bebasneue/BebasNeue-Regular.ttf",
    }
    f = ImageFont.truetype(paths[name], size)
    if wght is not None:
        try:
            f.set_variation_by_axes([wght])
        except Exception:
            pass
    return f


class Pic:
    """A picture being drawn: the image plus every line and word box drawn on it (in drawing order)."""

    def __init__(self, pid, w, h, bg):
        self.id, self.img = pid, Image.new("RGB", (w, h), bg)
        self.draw = ImageDraw.Draw(self.img)
        self.lines = []

    def line(self, text, f, x, y, fill, read, align="left", width=None, jitter=None, rng=None):
        """Draws one line word by word; x is the left edge (or the right / centre edge with align). Returns its height."""
        words = text.split()
        space = f.getlength(" ")
        total = sum(f.getlength(w) for w in words) + space * (len(words) - 1)
        if align == "right":
            x = x - total
        elif align == "center":
            x = x - total / 2
        elif align == "justify" and width and len(words) > 1:
            space = (width - sum(f.getlength(w) for w in words)) / (len(words) - 1)
        boxes = []
        for w in words:
            dy = rng.uniform(-jitter, jitter) if jitter else 0
            if jitter:
                # handwriting: each word on its own layer, slightly turned and lifted
                layer = Image.new("L", (int(f.getlength(w)) + 40, int(f.size * 2)), 0)
                ImageDraw.Draw(layer).text((20, f.size * 0.4), w, font=f, fill=255)
                layer = layer.rotate(rng.uniform(-jitter / 2, jitter / 2), resample=Image.BICUBIC, expand=False)
                px, py = int(x - 20), int(y + dy - f.size * 0.4)
                self.img.paste(Image.new("RGB", layer.size, fill), (px, py), layer)
                bb = layer.getbbox()
                boxes.append([px + bb[0], py + bb[1], px + bb[2], py + bb[3]])
            else:
                self.draw.text((x, y), w, font=f, fill=fill)
                boxes.append(list(self.draw.textbbox((x, y), w, font=f)))
            x += f.getlength(w) + space
        self.lines.append({"text": " ".join(words), "read": read, "words": [{"text": w, "box": b} for w, b in zip(words, boxes)]})
        return f.size

    def warp(self, H, size, fill):
        """Applies the homography H (destination from source) to the picture and every box."""
        Hi = np.linalg.inv(H)
        Hi = Hi / Hi[2, 2]
        self.img = self.img.transform(size, Image.PERSPECTIVE, tuple(Hi.flatten()[:8]), Image.BICUBIC, fillcolor=fill)
        self.draw = ImageDraw.Draw(self.img)
        for ln in self.lines:
            for wd in ln["words"]:
                wd["box"] = warp_box(H, wd["box"])

    def key(self, kind, captions=()):
        lines = []
        for i, ln in enumerate(self.lines):
            bs = [w["box"] for w in ln["words"]]
            box = [min(b[0] for b in bs), min(b[1] for b in bs), max(b[2] for b in bs), max(b[3] for b in bs)]
            lines.append({"id": f"{self.id}.{i + 1}", "order": i + 1, "text": ln["text"], "read": ln["read"],
                          "box": [round(v, 1) for v in box],
                          "words": [{"text": w["text"], "box": [round(v, 1) for v in w["box"]]} for w in ln["words"]]})
        return {"id": self.id, "kind": kind, "size": list(self.img.size), "lines": lines, "captions": list(captions)}


def warp_box(H, b):
    pts = np.array([[b[0], b[1], 1], [b[2], b[1], 1], [b[2], b[3], 1], [b[0], b[3], 1]], float).T
    q = H @ pts
    q = q[:2] / q[2]
    return [float(q[0].min()), float(q[1].min()), float(q[0].max()), float(q[1].max())]


def rotation(angle_deg, w, h):
    """Homography that turns a w×h picture by angle_deg about its centre and fits the result (returns H, new size)."""
    a = math.radians(angle_deg)
    c, s = math.cos(a), math.sin(a)
    nw, nh = int(abs(w * c) + abs(h * s)) + 2, int(abs(w * s) + abs(h * c)) + 2
    T1 = np.array([[1, 0, -w / 2], [0, 1, -h / 2], [0, 0, 1]])
    R = np.array([[c, s, 0], [-s, c, 0], [0, 0, 1]])
    T2 = np.array([[1, 0, nw / 2], [0, 1, nh / 2], [0, 0, 1]])
    return T2 @ R @ T1, (nw, nh)


def homography(src, dst):
    A = []
    for (x, y), (u, v) in zip(src, dst):
        A += [[x, y, 1, 0, 0, 0, -u * x, -u * y], [0, 0, 0, x, y, 1, -v * x, -v * y]]
    hvec = np.linalg.solve(np.array(A, float), np.array([c for p in dst for c in p], float))
    return np.append(hvec, 1).reshape(3, 3)


def paper(w, h, base, grain, seed, blotch=0):
    rng = np.random.default_rng(seed)
    a = np.ones((h, w, 3)) * np.array(base, float)
    a += rng.normal(0, grain, (h, w, 1))
    if blotch:
        small = rng.normal(0, 1, (h // 40 + 2, w // 40 + 2))
        big = np.array(Image.fromarray(((small - small.min()) / np.ptp(small) * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC), float)
        a -= (big[..., None] / 255.0) * blotch
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))


# ---------------------------------------------------------------- the pictures

def letter():
    p = Pic("p01", 1400, 1800, (244, 238, 224))
    p.img = paper(1400, 1800, (244, 238, 224), 4, 1)
    p.draw = ImageDraw.Draw(p.img)
    f, ink = font("courier", 34), (40, 38, 46)
    y = 130
    for t in ["12 Harbour Row", "Millbrook", "Westshire"]:
        y += p.line(t, f, 1260, y, ink, read=False, align="right") + 12
    y += 50
    p.line("14 March 1923", f, 1260, y, ink, read=False, align="right")
    y += 140
    for i, t in enumerate(["Dear Margaret,", "", "I write in haste, for the boat leaves at noon and",
                           "the harbour master will not wait for anyone.", "Your brother is safe, though he has lost his hat",
                           "and most of his patience. We shall be home by", "the end of the month if the weather holds.", "",
                           "Yours faithfully,", "", "Arthur Pennyworth"]):
        if t:
            p.line(t, f, 140, y, ink, read=True)
        y += 58
    return p


def note(pid, fname, size, lines, seed, angle, colour):
    rng = random.Random(seed)
    w, h = 1100, 760
    p = Pic(pid, w, h, colour)
    d = p.draw
    for yy in range(150, h - 40, 90):
        d.line([(60, yy + 62), (w - 60, yy + 62)], fill=(170, 190, 215), width=2)
    y = 150
    for t in lines:
        p.line(t, font(fname, size, 500 if fname in ("caveat", "dancing") else None), 90 + rng.uniform(-10, 25), y,
               (30, 40, 110), read=True, jitter=5, rng=rng)
        y += 90
    H, size2 = rotation(angle, w, h)
    p.warp(H, size2, (112, 82, 58))  # the note lies turned on a wooden table
    bg = paper(*size2, (112, 82, 58), 6, seed + 9, blotch=30)
    mask = Image.new("L", (w, h), 255).transform(size2, Image.PERSPECTIVE, tuple((np.linalg.inv(H) / np.linalg.inv(H)[2, 2]).flatten()[:8]), Image.BICUBIC)
    bg.paste(p.img, (0, 0), mask)
    p.img = bg
    return p


def clipping():
    w, h = 1500, 900
    p = Pic("p03", w, h, (236, 226, 200))
    p.img = paper(w, h, (236, 226, 200), 7, 3, blotch=18)
    p.draw = ImageDraw.Draw(p.img)
    ink = (34, 30, 28)
    hf = 76
    while font("playfair", hf, 800).getlength("STORM SWEEPS THE NORTHERN COAST") > w - 140:
        hf -= 2
    p.line("STORM SWEEPS THE NORTHERN COAST", font("playfair", hf, 800), w / 2, 60, ink, read=True, align="center")
    p.draw.line([(60, 170), (w - 60, 170)], fill=ink, width=3)
    f = font("oldstd", 27)
    colw, gap, x0, top, lh = 430, 45, 60, 205, 36
    first = ("Fishing boats were tossed like corks on Monday night as the worst gale in living memory struck the "
             "northern coast, tearing slates from roofs and flooding the lower streets of every harbour town.")
    rest = ("By morning the sea wall at Millbrook had given way in two places, and the lifeboat crew had been out three "
            "times before dawn. Nobody was lost, though several families spent the night in the church hall. | "
            "The harbour master said that he had never seen the water rise so quickly. Shopkeepers along the front "
            "were sweeping mud from their doorways by nine o'clock, and the baker gave away his loaves to anyone who "
            "asked. | Repairs to the sea wall are expected to take most of the summer. The council will meet on "
            "Thursday to decide how the cost is to be shared, and a public fund has already been opened at the bank. | "
            "Meanwhile the railway line along the cliff remains closed, and passengers for the south must travel by "
            "the inland road, which adds nearly an hour to the journey.")

    def wrap(text):
        out, cur = [], ""
        for wd in text.split():
            if f.getlength((cur + " " + wd).strip()) > colw:
                out.append(cur)
                cur = wd
            else:
                cur = (cur + " " + wd).strip()
        return out + [cur]

    lines = [(t, True) for t in wrap(first)] + [("", None)]
    for para in rest.split(" | "):
        lines += [(t, False) for t in wrap(para)] + [("", None)]
    per_col = -(-sum(1 for t, _ in lines) // 3)  # three balanced columns
    col, row = 0, 0
    for t, read in lines:
        if row >= per_col:
            col, row = col + 1, 0
        if t:
            last = (lines.index((t, read)) + 1 < len(lines) and lines[lines.index((t, read)) + 1][0] == "")
            p.line(t, f, x0 + col * (colw + gap), top + row * lh, ink, read=read,
                   align="left" if last else "justify", width=colw)
        if not (row == 0 and not t):
            row += 1
    for c in (1, 2):
        xx = x0 + c * (colw + gap) - gap / 2
        p.draw.line([(xx, top), (xx, h - 60)], fill=(120, 110, 95), width=1)
    return p


def poster():
    w, h = 1200, 1600
    p = Pic("p04", w, h, (196, 52, 44))
    d = p.draw
    d.rectangle([40, 40, w - 40, h - 40], outline=(245, 225, 170), width=10)
    p.line("GRAND BALLOON ASCENT", font("bebas", 150), w / 2, 200, (250, 236, 190), read=True, align="center")
    d.ellipse([400, 450, 800, 900], fill=(245, 225, 170))
    d.polygon([(470, 860), (730, 860), (650, 1010), (550, 1010)], fill=(245, 225, 170))
    d.rectangle([555, 1040, 645, 1100], fill=(90, 50, 30))
    y = 1170
    for t, s in [("Saturday 3rd June at 2 o'clock", 54), ("The Town Meadow, Millbrook", 54),
                 ("Admission sixpence. Children half price.", 42)]:
        y += p.line(t, font("playfair", s, 600), w / 2, y, (250, 236, 190), read=False, align="center") + 30
    return p


def poem():
    w, h = 1200, 1250
    p = Pic("p05", w, h, (250, 246, 236))
    f = font("literata-italic", 44)
    y = 130
    for t in ["The lamps are lit along the quay,", "The gulls have gone to rest,", "And every ship that sailed today",
              "Is turning from the west.", "", "So hush, my love, and close your eyes,", "The tide will bring them home,",
              "Beneath the quiet winter skies", "Across the silver foam."]:
        if t:
            p.line(t, f, 170, y, (40, 34, 30), read=True)
        y += 92 if t else 70
    return p


def epigraph():
    w, h = 1200, 700
    p = Pic("p06", w, h, (246, 240, 226))
    f = font("literata-italic", 46)
    y = 150
    for t in ["We are such stuff as dreams are made on,", "and our little life", "is rounded with a sleep."]:
        y += p.line(t, f, w / 2, y, (50, 40, 36), read=True, align="center") + 30
    p.line("William Shakespeare", font("literata", 38), w - 170, y + 50, (90, 70, 60), read=True, align="right")
    return p


def scene():
    w, h = 1600, 1000
    sky = np.linspace([150, 190, 230], [225, 235, 240], 600)
    base = np.zeros((h, w, 3))
    base[:600] = sky[:, None, :]
    base[600:] = [96, 140, 70]
    img = Image.fromarray(base.astype(np.uint8))
    d = ImageDraw.Draw(img)
    d.polygon([(0, 640), (500, 560), (1100, 600), (1600, 540), (1600, 1000), (0, 1000)], fill=(84, 126, 60))
    d.polygon([(700, 1000), (860, 600), (920, 600), (1150, 1000)], fill=(170, 150, 110))  # the road
    for x in (200, 1350):
        d.ellipse([x - 120, 330, x + 120, 600], fill=(52, 92, 48))
        d.rectangle([x - 15, 560, x + 15, 680], fill=(90, 60, 40))
    # the sign board, drawn flat and then turned into the scene
    bw, bh = 700, 420
    sign = Pic("p07", bw, bh, (238, 232, 210))
    sign.draw.rectangle([8, 8, bw - 8, bh - 8], outline=(40, 40, 40), width=8)
    sign.line("SLOW", font("manrope", 120, 800), bw / 2, 40, (30, 30, 30), read=True, align="center")
    sign.line("BRIDGE AHEAD", font("manrope", 78, 800), bw / 2, 200, (30, 30, 30), read=True, align="center")
    sign.line("Carts keep left", font("manrope", 46, 600), bw / 2, 318, (30, 30, 30), read=True, align="center")
    dst = [(330, 250), (900, 330), (880, 640), (320, 610)]  # turned about 10° and seen a little from the side
    H = homography([(0, 0), (bw, 0), (bw, bh), (0, bh)], dst)
    d.rectangle([590, 600, 620, 860], fill=(80, 60, 40))  # its post
    sign.warp(H, (w, h), (0, 0, 0))
    mask = Image.new("L", (bw, bh), 255).transform((w, h), Image.PERSPECTIVE,
                                                   tuple((np.linalg.inv(H) / np.linalg.inv(H)[2, 2]).flatten()[:8]), Image.BICUBIC)
    img.paste(sign.img, (0, 0), mask)
    sign.img = img
    return sign


def textured():
    w, h = 1400, 800
    rng = np.random.default_rng(8)
    yy, xx = np.mgrid[0:h, 0:w]
    a = np.zeros((h, w, 3))
    t = xx / w
    a[..., 0] = 30 + 190 * t
    a[..., 1] = 110 + 20 * np.sin(yy / 37.0) + 10 * t
    a[..., 2] = 120 - 80 * t
    a += rng.normal(0, 14, (h, w, 1))
    small = rng.normal(0, 1, (h // 25, w // 25))
    big = np.array(Image.fromarray(((small - small.min()) / np.ptp(small) * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC), float)
    a += (big[..., None] - 128) * 0.25
    p = Pic("p08", w, h, (0, 0, 0))
    p.img = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.6))
    p.draw = ImageDraw.Draw(p.img)
    f = font("fraunces", 84)
    p.line("The tide waits for no one,", f, w / 2, 260, (250, 236, 200), read=True, align="center")
    p.line("not even the king.", f, w / 2, 400, (250, 236, 200), read=True, align="center")
    return p


def lowres(p1):
    p = Pic("p09", 600, int(600 * p1.img.size[1] / p1.img.size[0]), (0, 0, 0))
    s = 600 / p1.img.size[0]
    p.img = p1.img.resize(p.img.size, Image.LANCZOS)
    p.lines = [{"text": ln["text"], "read": ln["read"],
                "words": [{"text": wd["text"], "box": [v * s for v in wd["box"]]} for wd in ln["words"]]} for ln in p1.lines]
    return p


def dark():
    w, h = 1300, 800
    p = Pic("p10", w, h, (0, 0, 0))
    rng = np.random.default_rng(10)
    a = np.ones((h, w, 3)) * 20 + rng.normal(0, 5, (h, w, 1))
    yy, xx = np.mgrid[0:h, 0:w]
    a *= (1.15 - 0.6 * (((xx - w / 2) / w) ** 2 + ((yy - h / 2) / h) ** 2))[..., None]
    p.img = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))
    p.draw = ImageDraw.Draw(p.img)
    f = font("literata", 60)
    y = 230
    for t in ["Here lies the wine of", "the old house, laid down", "in the year of the comet."]:
        y += p.line(t, f, w / 2, y, (82, 78, 72), read=True, align="center") + 50
    return p


def map_():
    w, h = 1400, 1100
    p = Pic("p11", w, h, (238, 230, 205))
    d = p.draw
    d.line([(100, 0), (300, 300), (420, 520), (700, 640), (1000, 820), (1300, 1100)], fill=(110, 150, 200), width=26, joint="curve")
    d.ellipse([950, 180, 1200, 360], fill=(140, 175, 215))
    for cx, cy in [(330, 760), (380, 820), (290, 840), (430, 760)]:
        d.polygon([(cx, cy - 40), (cx - 30, cy + 20), (cx + 30, cy + 20)], fill=(70, 110, 60))
    d.line([(0, 980), (600, 900), (1400, 620)], fill=(150, 100, 70), width=8)
    d.rectangle([700, 380, 760, 440], fill=(120, 80, 60))
    d.polygon([(700, 380), (730, 340), (760, 380)], fill=(120, 80, 60))
    f = font("patrick", 46)
    for t, x, y in [("Millbrook", 790, 380), ("Old Quarry", 980, 390), ("River Tane", 470, 560),
                    ("Hollow Wood", 220, 880), ("North Road", 900, 760), ("Church", 650, 300)]:
        p.line(t, f, x, y, (60, 45, 35), read=False)
    return p


def no_text():
    w, h = 1400, 900
    img = Image.new("RGB", (w, h), (210, 225, 235))
    d = ImageDraw.Draw(img)
    d.ellipse([1050, 90, 1210, 250], fill=(250, 220, 120))
    d.polygon([(0, 620), (300, 300), (600, 620)], fill=(120, 130, 150))
    d.polygon([(400, 640), (800, 220), (1200, 640)], fill=(100, 110, 135))
    d.rectangle([0, 600, w, h], fill=(90, 130, 80))
    for x in range(40, w, 90):  # a fence: thin upright strokes, the kind that fools text detectors
        d.rectangle([x, 640, x + 12, 760], fill=(240, 240, 235))
    d.rectangle([0, 680, w, 694], fill=(240, 240, 235))
    p = Pic("p12", w, h, (0, 0, 0))
    p.img = img
    return p


def ledger():
    w, h = 1300, 1000
    p = Pic("p13", w, h, (240, 236, 220))
    p.img = paper(w, h, (240, 236, 220), 4, 13)
    p.draw = ImageDraw.Draw(p.img)
    d, f, ink = p.draw, font("courier", 36), (40, 40, 60)
    for yy in range(160, 900, 90):
        d.line([(80, yy + 52), (w - 80, yy + 52)], fill=(180, 160, 150), width=2)
    d.line([(300, 120), (300, 870)], fill=(200, 120, 120), width=3)
    d.line([(1000, 120), (1000, 870)], fill=(200, 120, 120), width=3)
    y = 160
    for date, item, amt in [("3 Mar", "Lamp oil", "2s 6d"), ("5 Mar", "Rope, ten yards", "4s 0d"),
                            ("9 Mar", "Paint for the boat", "7s 3d"), ("12 Mar", "Bread and cheese", "1s 2d"),
                            ("14 Mar", "Mending the sail", "0s 9d")]:
        # one row = one line: the key reads a row from left to right
        words_before = len(p.lines)
        p.line(date, f, 110, y, ink, read=False)
        p.line(item, f, 330, y, ink, read=False)
        p.line(amt, f, 1180, y, ink, read=False, align="right")
        row = p.lines[words_before:]
        p.lines[words_before:] = [{"text": " ".join(r["text"] for r in row), "read": False,
                                   "words": [wd for r in row for wd in r["words"]]}]
        y += 90
    p.line("Owed to Mr Hale: fifteen shillings.", f, 330, y + 30, ink, read=True)
    return p


# ---------------------------------------------------------------- the book

def chapters(pics):
    """(title, [paragraph or ('pic', id, caption, caption_read)]) for each chapter. What the narrator says is the text,
    then (at each picture) its read lines and read caption, then the text after."""
    return [
        ("The Letter", ["Margaret found the envelope under the door on a wet Tuesday morning. Inside was a single typed page.",
                        "She sat by the window and read it slowly.", ("pic", "p01", None, False),
                        "She folded the letter twice and put it in her coat pocket. Then she went to find her boots."]),
        ("Notes on the Table", ["The kitchen table was covered with notes, and each one was in a different hand.",
                                "The first was from her mother.", ("pic", "p02a", None, False),
                                "The second had been pushed under the sugar bowl.", ("pic", "p02b", None, False),
                                "The third was written in a careful, looping script that she did not know.",
                                ("pic", "p02c", None, False), "Margaret read it twice and felt her heart beat faster."]),
        ("News from the Coast", ["Her father had cut a piece from the morning paper and pinned it above the stove.",
                                 ("pic", "p03", None, False),
                                 "The rest of the article went on about the sea wall, but nobody in the house had read that far."]),
        ("The Summer Fair", ["By the church gate a bright red poster had been pasted over the old notices. It said only one thing that mattered.",
                             ("pic", "p04", "A poster from the summer fair.", False),
                             "Children stood in front of it for a long time, pointing at the picture."]),
        ("A Song for the Harbour", ["On the back of the poster someone had copied out a song that the fishermen's wives used to sing.",
                                    ("pic", "p05", None, False), "Nobody remembered who had written it."]),
        ("Before the Journey", ["Arthur had written a line at the front of his travel book.", ("pic", "p06", None, False),
                                "He said it helped him to sleep on the boat."]),
        ("The Road to the Bridge", ["The road turned sharply after the last farm, and an old sign leaned out over the ditch.",
                                    ("pic", "p07", None, False), "Margaret slowed her bicycle and kept to the left."]),
        ("Words on the Wall", ["Someone had painted a saying across the boathouse wall, in pale letters on the green and orange boards.",
                               ("pic", "p08", None, False), "The paint was peeling, but the words could still be read."]),
        ("A Second Copy", ["A smaller copy of Arthur's letter, smudged and creased, had been kept in the kitchen drawer.",
                           ("pic", "p09", None, False), "It said exactly the same thing as the first."]),
        ("The Cellar", ["Nobody had lit the cellar lamp, and the label on the last barrel was hard to see in the gloom.",
                        ("pic", "p10", None, False), "Margaret laughed, and climbed back up the stairs."]),
        ("The Valley", ["Arthur's map of the valley hung in the hall.", ("pic", "p11", "The valley, as Arthur drew it.", True),
                        "Margaret traced the way to the bridge with her finger."]),
        ("The View from the Hill", ["From the top of the hill she could see the whole valley spread out below her.",
                                    ("pic", "p12", None, False), "She sat on the stile and waited for the bell."]),
        ("The Account Book", ["Her brother's account book lay open on the desk, with a list of everything he had bought for the boat.",
                              "At the bottom of the page he had written a reminder.", ("pic", "p13", None, False),
                              "Margaret closed the book and went to meet the boat."]),
    ]


def para_html(t):
    return f"<p>{escape(t)}</p>"


def build(out):
    os.makedirs(os.path.join(out, "pictures"), exist_ok=True)
    p1 = letter()
    pics = [p1,
            note("p02a", "caveat", 64, ["Gone to the market for eggs.", "Back before the kettle boils.", "Do not let the cat out!"], 21, -4, (250, 246, 220)),
            note("p02b", "indie", 52, ["Tom, the key is under", "the blue flower pot", "by the garden gate."], 22, 3, (255, 250, 235)),
            note("p02c", "dancing", 60, ["Meet me at the bridge", "when the church bell rings", "seven times. Come alone."], 23, -2, (246, 240, 230)),
            clipping(), poster(), poem(), epigraph(), scene(), textured(), lowres(p1), dark(), map_(), no_text(), ledger()]
    kinds = {"p01": "typed letter", "p02a": "handwriting (Caveat)", "p02b": "handwriting (Indie Flower)",
             "p02c": "handwriting (Dancing Script)", "p03": "newspaper clipping, 3 columns", "p04": "poster, display type",
             "p05": "poem", "p06": "epigraph", "p07": "sign at an angle in a scene", "p08": "text on a textured background",
             "p09": "low resolution (600 px)", "p10": "dark picture", "p11": "map (labels not read)", "p12": "no text",
             "p13": "ledger (last line read)"}
    byid = {p.id: p for p in pics}
    files = {}
    for p in pics:
        ext = "png" if p.id in ("p11", "p12") else "jpg"
        name = f"{p.id}.{ext}"
        path = os.path.join(out, "pictures", name)
        if ext == "jpg":
            p.img.save(path, quality=70 if p.id == "p09" else 88)
        else:
            p.img.save(path)
        files[p.id] = name

    chs = chapters(byid)
    captions = {}
    for _, body in chs:
        for item in body:
            if isinstance(item, tuple) and item[2]:
                captions[item[1]] = {"text": item[2], "read": item[3]}
    key = {"title": TITLE, "pictures": [dict(byid[p.id].key(kinds[p.id], [captions[p.id]] if p.id in captions else []),
                                             file=files[p.id]) for p in pics]}

    narration, xhtml = [], []
    words_num = ["One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve", "Thirteen"]
    for n, (title, body) in enumerate(chs):
        narration.append({"chapter": n + 1, "kind": "text", "text": f"Chapter {words_num[n]}. {title}."})
        html = [f"<h1>Chapter {words_num[n]}. {escape(title)}</h1>"]
        for item in body:
            if isinstance(item, str):
                narration.append({"chapter": n + 1, "kind": "text", "text": item})
                html.append(para_html(item))
            else:
                _, pid, cap, cap_read = item
                fig = f'<figure><img src="images/{files[pid]}" alt=""/>'
                if cap:
                    fig += f"<figcaption>{escape(cap)}</figcaption>"
                html.append(fig + "</figure>")
                for ln in byid[pid].key("")["lines"]:
                    if ln["read"]:
                        narration.append({"chapter": n + 1, "kind": "line", "picture": pid, "line": ln["id"], "text": ln["text"]})
                if cap and cap_read:
                    narration.append({"chapter": n + 1, "kind": "caption", "picture": pid, "text": cap})
        xhtml.append((f"ch{n + 1:02d}.xhtml", title, "\n".join(html)))

    # what Reed itself knows about each chapter: its heading and paragraphs, and where each picture (and caption) is
    known = []
    for n, (title, body) in enumerate(chs):
        items = [{"kind": "text", "text": f"Chapter {words_num[n]}. {title}."}]
        for item in body:
            if isinstance(item, str):
                items.append({"kind": "text", "text": item})
            else:
                items.append({"kind": "picture", "picture": item[1], "caption": item[2] or ""})
        known.append({"chapter": n + 1, "items": items})
    with open(os.path.join(out, "chapters.json"), "w") as fh:
        json.dump(known, fh, indent=1)
    with open(os.path.join(out, "key.json"), "w") as fh:
        json.dump(key, fh, indent=1)
    with open(os.path.join(out, "narration.json"), "w") as fh:
        json.dump(narration, fh, indent=1)
    write_epub(os.path.join(out, f"{TITLE}.epub"), xhtml, out, files)
    lines = [ln for p in key["pictures"] for ln in p["lines"]]
    print(f"{out}: {len(pics)} pictures, {len(lines)} lines ({sum(l['read'] for l in lines)} read), "
          f"{len(chs)} chapters, {len(narration)} spoken pieces")


def write_epub(path, xhtml, out, files):
    book_id = str(uuid.uuid5(uuid.NAMESPACE_URL, "reed-test-pictures-51"))
    manifest = "\n".join(f'<item id="c{i}" href="{n}" media-type="application/xhtml+xml"/>' for i, (n, _, _) in enumerate(xhtml))
    manifest += '\n<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>'
    manifest += "\n" + "\n".join(f'<item id="i{pid}" href="images/{f}" media-type="image/{"png" if f.endswith("png") else "jpeg"}"/>'
                                 for pid, f in files.items())
    spine = "\n".join(f'<itemref idref="c{i}"/>' for i in range(len(xhtml)))
    opf = f"""<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="uid">urn:uuid:{book_id}</dc:identifier><dc:title>{TITLE}</dc:title><dc:creator>Reed tests</dc:creator>
<dc:language>en</dc:language><meta property="dcterms:modified">2026-11-26T00:00:00Z</meta>
</metadata><manifest>
{manifest}
</manifest><spine>
{spine}
</spine></package>"""
    nav = ("<?xml version='1.0' encoding='utf-8'?>\n<html xmlns='http://www.w3.org/1999/xhtml' xmlns:epub='http://www.idpf.org/2007/ops'>"
           "<head><title>Contents</title></head><body><nav epub:type='toc'><ol>"
           + "".join(f"<li><a href='{n}'>{escape(t)}</a></li>" for n, t, _ in xhtml) + "</ol></nav></body></html>")
    with zipfile.ZipFile(path, "w") as z:
        z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml", '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
                   '<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>',
                   compress_type=zipfile.ZIP_DEFLATED)
        z.writestr("OEBPS/content.opf", opf, compress_type=zipfile.ZIP_DEFLATED)
        z.writestr("OEBPS/nav.xhtml", nav, compress_type=zipfile.ZIP_DEFLATED)
        for n, t, body in xhtml:
            z.writestr(f"OEBPS/{n}", "<?xml version='1.0' encoding='utf-8'?>\n<html xmlns='http://www.w3.org/1999/xhtml'>"
                       f"<head><title>{escape(t)}</title></head><body>{body}</body></html>", compress_type=zipfile.ZIP_DEFLATED)
        for f in files.values():
            z.write(os.path.join(out, "pictures", f), f"OEBPS/images/{f}", compress_type=zipfile.ZIP_STORED)


if __name__ == "__main__":
    build(sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "testdata/ocr-51"))
