#!/usr/bin/env python3
"""
Makes "Reed Test Comic" (Step 48): a made-up comic for testing Reed's page reader, as a CBZ and as a folder of pictures;
and "Reed Test Manga" (Step 48b): a made-up manga with a ComicInfo.xml, plus a copy whose ComicInfo.xml is broken.

    python3 tools/make-test-comic.py [out_dir]      (default: testdata/comics; testdata/ is git-ignored)

What's in it, and what each part proves:
- 24 pages, each with its page number drawn large, three panel outlines and an arrow pointing the reading direction
  (left to right): the order on screen must be 1, 2, 3 … 24.
- Two folders, "Part 1" (pages 1–12) and "Part 2" (pages 13–24), with names like page2 / page10: natural order, folder by
  folder (a plain alphabetical sort would put page10 before page2, and page13 before page2).
- Page 7 is huge (4000 × 6000 px): it must be decoded at screen size, never in full.
- Page 12 is a landscape double-page spread (3600 × 1800).
- Even pages are JPEG, odd ones PNG (the JPEGs are made with macOS's own `sips`). No WebP: nothing on the Mac writes it.
- Junk that must be skipped: __MACOSX/ with "._" files, .DS_Store, Thumbs.db, notes.txt.

"Reed Test Manga" (Step 48b), what each part proves:
- 16 pages (1200 × 1800), each arrow pointing LEFT (read right to left).
- ComicInfo.xml: Title "The Paper Lantern", Series "Reed Test Manga", Number 3, Writer "R. Tester" → the title
  "Reed Test Manga #3: The Paper Lantern" and the writer as the author line; Manga = YesAndRightToLeft → opens right to
  left by itself; the FrontCover is page 3's picture (Image="2", not the first file; page 3 has the thick oxblood frame) →
  the cover; Bookmark names on page 5 ("Chapter 2") and page 11 ("The duel") → those pages start bookmarked with that note.
- "Reed Test Manga (broken).cbz": the same pages, its ComicInfo.xml cut off mid-tag → imports fine, named from the file.

Python's standard library only (PNGs written with zlib). Takes a minute (the huge page).
"""
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile
import zlib
import struct

TITLE = "Reed Test Comic"
PAGES = 24
NORMAL = (1200, 1800)
HUGE_PAGE, HUGE = 7, (4000, 6000)
SPREAD_PAGE, SPREAD = 12, (3600, 1800)

PAPER = (251, 246, 236)
INK = (43, 26, 23)
OXBLOOD = (90, 30, 36)
TINTS = [(233, 216, 180), (192, 138, 91), (207, 224, 224), (220, 202, 168), (198, 214, 190), (230, 196, 196)]


class Canvas:
    def __init__(self, w, h, colour):
        self.w, self.h = w, h
        self.px = bytearray(bytes(colour) * (w * h))

    def rect(self, x0, y0, x1, y1, colour):
        x0, x1 = max(0, int(x0)), min(self.w, int(x1))
        y0, y1 = max(0, int(y0)), min(self.h, int(y1))
        if x1 <= x0 or y1 <= y0:
            return
        row = bytes(colour) * (x1 - x0)
        for y in range(y0, y1):
            i = (y * self.w + x0) * 3
            self.px[i:i + len(row)] = row

    def frame(self, x0, y0, x1, y1, t, colour):
        self.rect(x0, y0, x1, y0 + t, colour)
        self.rect(x0, y1 - t, x1, y1, colour)
        self.rect(x0, y0, x0 + t, y1, colour)
        self.rect(x1 - t, y0, x1, y1, colour)

    def arrow_right(self, x0, y, length, thick, colour):
        """A thick arrow pointing right: the shaft, then a triangle head (filled row by row)."""
        head = thick * 3
        self.rect(x0, y - thick / 2, x0 + length - head, y + thick / 2, colour)
        for dy in range(-int(head), int(head) + 1):
            reach = head * (1 - abs(dy) / head)
            self.rect(x0 + length - head, y + dy, x0 + length - head + reach, y + dy + 1, colour)

    def arrow_left(self, x0, y, length, thick, colour):
        """A thick arrow pointing left (the manga's reading direction)."""
        head = thick * 3
        self.rect(x0 + head, y - thick / 2, x0 + length, y + thick / 2, colour)
        for dy in range(-int(head), int(head) + 1):
            reach = head * (1 - abs(dy) / head)
            self.rect(x0 + head - reach, y + dy, x0 + head, y + dy + 1, colour)

    def png(self):
        raw = bytearray()
        stride = self.w * 3
        for y in range(self.h):
            raw.append(0)
            raw += self.px[y * stride:(y + 1) * stride]

        def chunk(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
        return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", self.w, self.h, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b""))


# Seven-segment digits: which of a b c d e f g are on
SEGMENTS = {
    "0": "abcdef", "1": "bc", "2": "abged", "3": "abgcd", "4": "fgbc",
    "5": "afgcd", "6": "afgedc", "7": "abc", "8": "abcdefg", "9": "abcdfg",
}


def digit(c, ch, x, y, w, h, t, colour):
    on = SEGMENTS[ch]
    if "a" in on: c.rect(x, y, x + w, y + t, colour)
    if "g" in on: c.rect(x, y + h / 2 - t / 2, x + w, y + h / 2 + t / 2, colour)
    if "d" in on: c.rect(x, y + h - t, x + w, y + h, colour)
    if "f" in on: c.rect(x, y, x + t, y + h / 2, colour)
    if "b" in on: c.rect(x + w - t, y, x + w, y + h / 2, colour)
    if "e" in on: c.rect(x, y + h / 2, x + t, y + h, colour)
    if "c" in on: c.rect(x + w - t, y + h / 2, x + w, y + h, colour)


def number(c, text, cx, cy, h, colour):
    w = h * 0.55
    t = h * 0.12
    gap = h * 0.18
    total = len(text) * w + (len(text) - 1) * gap
    x = cx - total / 2
    for ch in text:
        digit(c, ch, x, cy - h / 2, w, h, t, colour)
        x += w + gap


def page(n, manga=False):
    w, h = NORMAL if manga else HUGE if n == HUGE_PAGE else SPREAD if n == SPREAD_PAGE else NORMAL
    c = Canvas(w, h, PAPER)
    u = min(w, h) / 100  # one unit = 1% of the short side
    tint = TINTS[n % len(TINTS)]
    m, t = 5 * u, max(2, int(0.8 * u))
    if n == SPREAD_PAGE and not manga:
        # a spread: two pages side by side, a big panel across both
        c.rect(w / 2 - u / 4, 0, w / 2 + u / 4, h, (220, 210, 190))
        c.rect(m, m, w - m, h * 0.62, tint)
        c.frame(m, m, w - m, h * 0.62, t, INK)
        for i in range(4):
            x0 = m + i * (w - 2 * m) / 4
            c.rect(x0 + u, h * 0.66, x0 + (w - 2 * m) / 4 - u, h - m, TINTS[(n + i + 1) % len(TINTS)])
            c.frame(x0 + u, h * 0.66, x0 + (w - 2 * m) / 4 - u, h - m, t, INK)
        number(c, str(n), w / 2, h * 0.33, 28 * u, INK)
        c.arrow_right(w * 0.3, h * 0.82, w * 0.4, 3 * u, OXBLOOD)
    else:
        # three panels: a wide one on top, two below; the number in the top one, the arrow across the bottom
        c.rect(m, m, w - m, h * 0.45, tint)
        c.frame(m, m, w - m, h * 0.45, t, INK)
        c.rect(m, h * 0.48, w / 2 - u, h - m, TINTS[(n + 2) % len(TINTS)])
        c.frame(m, h * 0.48, w / 2 - u, h - m, t, INK)
        c.rect(w / 2 + u, h * 0.48, w - m, h - m, TINTS[(n + 4) % len(TINTS)])
        c.frame(w / 2 + u, h * 0.48, w - m, h - m, t, INK)
        cover = MANGA_COVER if manga else 1
        number(c, str(n), w / 2, h * 0.25, 30 * u, INK if n != cover else OXBLOOD)
        if manga:
            c.arrow_left(w * 0.18, h * 0.74, w * 0.64, 3 * u, OXBLOOD)
        else:
            c.arrow_right(w * 0.18, h * 0.74, w * 0.64, 3 * u, OXBLOOD)
        if n == cover:  # the cover: a thick oxblood frame, so it's easy to spot in the Library
            c.frame(0, 0, w, h, int(3 * u), OXBLOOD)
        if n == HUGE_PAGE and not manga:  # the huge page: a fine checkerboard strip that would alias if decoded badly
            for i in range(0, int(w - 2 * m), int(u)):
                if (i // int(u)) % 2 == 0:
                    c.rect(m + i, h * 0.46, m + i + u, h * 0.47, INK)
    return c


def name_for(n):
    folder = "Part 1" if n <= 12 else "Part 2"
    ext = "jpg" if n % 2 == 0 else "png"
    return f"{folder}/page{n}.{ext}"


MANGA = "Reed Test Manga"
MANGA_PAGES = 16
MANGA_COVER = 3  # page 3 (Image="2") is the FrontCover
MANGA_INFO = """<?xml version="1.0" encoding="utf-8"?>
<ComicInfo xmlns:xsd="http://www.w3.org/2001/XMLSchema" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
  <Title>The Paper Lantern</Title>
  <Series>Reed Test Manga</Series>
  <Number>3</Number>
  <Writer>R. Tester</Writer>
  <Manga>YesAndRightToLeft</Manga>
  <PageCount>16</PageCount>
  <Pages>
    <Page Image="0" ImageWidth="1200" ImageHeight="1800" />
    <Page Image="2" Type="FrontCover" ImageWidth="1200" ImageHeight="1800" />
    <Page Image="4" Bookmark="Chapter 2" />
    <Page Image="10" Bookmark="The duel" />
  </Pages>
</ComicInfo>
"""


def make_manga(out, work):
    """Reed Test Manga.cbz (with its ComicInfo.xml) and Reed Test Manga (broken).cbz (the same, ComicInfo.xml cut off)."""
    pages = []
    for n in range(1, MANGA_PAGES + 1):
        png = os.path.join(work, f"m{n}.png")
        with open(png, "wb") as f:
            f.write(page(n, manga=True).png())
        pages.append((f"{n:02d}.png", png))
        print(f"manga page {n} → {n:02d}.png")
    for name, info in ((f"{MANGA}.cbz", MANGA_INFO), (f"{MANGA} (broken).cbz", MANGA_INFO[:MANGA_INFO.index("<Writer>") + 12])):
        path = os.path.join(out, name)
        with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as z:
            z.writestr("ComicInfo.xml", info)
            for k, v in pages:
                z.write(v, k)
        print(f"{path} ({os.path.getsize(path) // 1024} KB)")


def main():
    out = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "testdata", "comics"))
    os.makedirs(out, exist_ok=True)
    folder = os.path.join(out, f"{TITLE} (folder)")
    shutil.rmtree(folder, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="reed-comic-")
    try:
        files = {}
        for n in range(1, PAGES + 1):
            c = page(n)
            png = os.path.join(work, f"p{n}.png")
            with open(png, "wb") as f:
                f.write(c.png())
            if n % 2 == 0:
                jpg = os.path.join(work, f"p{n}.jpg")
                subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "85", png, "--out", jpg], check=True, capture_output=True)
                files[name_for(n)] = jpg
            else:
                files[name_for(n)] = png
            print(f"page {n}: {c.w} × {c.h} → {name_for(n)}")
        junk = {
            "__MACOSX/Part 1/._page1.png": b"\x00\x05\x16\x07 resource fork",
            "__MACOSX/._Part 1": b"\x00\x05\x16\x07",
            ".DS_Store": b"\x00\x00\x00\x01Bud1",
            "Part 1/.DS_Store": b"\x00\x00\x00\x01Bud1",
            "Thumbs.db": b"\xd0\xcf\x11\xe0 thumbs",
            "notes.txt": b"Reed Test Comic: made by tools/make-test-comic.py. Not a page.\n",
        }
        # the CBZ, entries in a scrambled order on purpose (Reed must sort them itself)
        cbz = os.path.join(out, f"{TITLE}.cbz")
        order = sorted(files, key=lambda k: (hash(k) % 7, k))
        with zipfile.ZipFile(cbz, "w", zipfile.ZIP_STORED) as z:
            for k, v in junk.items():
                z.writestr(k, v)
            for k in order:
                z.write(files[k], k)
        # the folder version (the same pages and junk; no __MACOSX: that only appears inside archives)
        for k, src in files.items():
            dst = os.path.join(folder, k)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(src, dst)
        for k, v in junk.items():
            if k.startswith("__MACOSX"):
                continue
            dst = os.path.join(folder, k)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            with open(dst, "wb") as f:
                f.write(v)
        print(f"\n{cbz} ({os.path.getsize(cbz) // 1024} KB)\n{folder}/")
        make_manga(out, work)
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
