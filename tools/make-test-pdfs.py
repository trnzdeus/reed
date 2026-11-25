#!/usr/bin/env python3
"""Makes Step 50's PDF comic test files in testdata/comics/pdf/ (git-ignored; every name and title says "TEST 50").

    <python with Pillow> tools/make-test-pdfs.py

Needs Pillow (any Python with it, e.g. a venv: python3 -m venv v && v/bin/pip install pillow) and qpdf
(`brew install qpdf`) for the password-protected copy. Makes:
- Reed Test Comic TEST 50.pdf: Reed Test Comic's 24 pages (pictures), each scaled to the same height, so the spread
  (page 12) is a landscape page twice as wide.
- Reed Test Vector TEST 50.pdf: 3 pages drawn with lines and text (no pictures): fine lines and tiny letters that stay
  sharp at any zoom only if the page is redrawn, not stretched.
- Reed Test Mixed Sizes TEST 50.pdf: a US comic page, a landscape spread and a small square page (vector).
- Reed Test Comic TEST 50 (locked).pdf: the comic with a password (qpdf, AES-256, password "ReedTest").
- Reed Test Comic TEST 50 (cut short).pdf: the comic's first half of the bytes.
- Reed Test Many Pages TEST 50.pdf: 2,001 tiny pages (one over Reed's 2,000 limit).
- Brides Diary 007 TEST 50.pdf: Bride's Diary's 36 big scans as a PDF (the biggest test PDF), if the CBZ is there.
"""
import io
import os
import subprocess
import sys
import tempfile
import zipfile

from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
COMICS = os.path.join(ROOT, "testdata", "comics")
OUT = os.path.join(COMICS, "pdf")


def natural(name):
    import re
    return [int(t) if t.isdigit() else t.lower() for t in re.split(r"(\d+)", name)]


def pictures_pdf(cbz, out, title, height=1800):
    """A PDF of a CBZ's pictures in order, each scaled to [height] px tall (150 dpi), JPEG inside."""
    with zipfile.ZipFile(cbz) as z:
        names = sorted([n for n in z.namelist() if n.lower().endswith((".jpg", ".jpeg", ".png", ".webp")) and "__MACOSX" not in n
                        and not os.path.basename(n).startswith(".")], key=natural)
        pages = []
        for n in names:
            im = Image.open(io.BytesIO(z.read(n))).convert("RGB")
            if im.height != height:
                im = im.resize((max(1, round(im.width * height / im.height)), height), Image.LANCZOS)
            pages.append(im)
    pages[0].save(out, "PDF", save_all=True, append_images=pages[1:], resolution=150.0, title=title, quality=85)
    print(f"{os.path.getsize(out):>12,}  {os.path.basename(out)}  ({len(pages)} pages)")


def hand_pdf(out, title, pages):
    """A PDF written by hand: [pages] = (width pt, height pt, content stream). Helvetica for text, no pictures."""
    objs = []  # index 0 → object 1

    def add(body):
        objs.append(body)
        return len(objs)

    font = add(b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    pages_id = len(objs) + 2 * len(pages) + 1  # the Pages object comes after every page and content stream
    kids = []
    for (w, h, stream) in pages:
        c = add(b"<< /Length %d >>\nstream\n" % len(stream) + stream + b"\nendstream")
        kids.append(add(b"<< /Type /Page /Parent %d 0 R /MediaBox [0 0 %s %s] /Contents %d 0 R /Resources << /Font << /F1 %d 0 R >> >> >>"
                        % (pages_id, str(w).encode(), str(h).encode(), c, font)))
    assert add(b"<< /Type /Pages /Kids [" + b" ".join(b"%d 0 R" % k for k in kids) + b"] /Count %d >>" % len(kids)) == pages_id
    info = add(b"<< /Title (" + title.encode() + b") /Producer (Reed tools/make-test-pdfs.py) >>")
    catalog = add(b"<< /Type /Catalog /Pages %d 0 R >>" % pages_id)
    data = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = []
    for i, body in enumerate(objs, 1):
        offsets.append(len(data))
        data += b"%d 0 obj\n" % i + body + b"\nendobj\n"
    xref = len(data)
    data += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1)
    for o in offsets:
        data += b"%010d 00000 n \n" % o
    data += b"trailer\n<< /Size %d /Root %d 0 R /Info %d 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objs) + 1, catalog, info, xref)
    open(out, "wb").write(data)
    print(f"{len(data):>12,}  {os.path.basename(out)}  ({len(pages)} pages)")


def vector_page(w, h, label):
    """A frame, a grid of hairlines, a fan of fine lines and lines of text down to 2 pt (unreadable unless redrawn)."""
    s = []
    s.append("0.35 0.12 0.14 RG 4 w 12 12 %g %g re S" % (w - 24, h - 24))
    s.append("0.2 g BT /F1 %g Tf 30 %g Td (%s) Tj ET" % (min(w, h) / 12, h - 30 - min(w, h) / 12, label))
    s.append("0.1 w 0 G")
    step = 10
    for x in range(30, int(w) - 30, step):
        s.append("%d 60 m %d %g l S" % (x, x, h * 0.45))
    for i in range(0, 90, 3):
        import math
        a = math.radians(i)
        s.append("%g %g m %g %g l S" % (w / 2, h * 0.5, w / 2 + math.cos(a) * w * 0.4, h * 0.5 + math.sin(a) * h * 0.3))
    y = h * 0.42
    for size in (12, 8, 6, 4, 3, 2):
        s.append("BT /F1 %d Tf 30 %g Td (%d pt: The quick brown fox jumps over the lazy dog 0123456789) Tj ET" % (size, y, size))
        y -= size * 1.8 + 4
    return "\n".join(s).encode()


def main():
    os.makedirs(OUT, exist_ok=True)
    comic = os.path.join(OUT, "Reed Test Comic TEST 50.pdf")
    pictures_pdf(os.path.join(COMICS, "Reed Test Comic.cbz"), comic, "Reed Test Comic TEST 50")
    hand_pdf(os.path.join(OUT, "Reed Test Vector TEST 50.pdf"), "Reed Test Vector TEST 50",
             [(477, 738, vector_page(477, 738, "Vector page %d" % i)) for i in (1, 2, 3)])
    hand_pdf(os.path.join(OUT, "Reed Test Mixed Sizes TEST 50.pdf"), "Reed Test Mixed Sizes TEST 50", [
        (477, 738, vector_page(477, 738, "1: a comic page")),
        (954, 738, vector_page(954, 738, "2: a landscape spread, twice as wide")),
        (300, 300, vector_page(300, 300, "3: small square")),
        (477, 738, vector_page(477, 738, "4: a comic page again")),
    ])
    locked = os.path.join(OUT, "Reed Test Comic TEST 50 (locked).pdf")
    subprocess.run(["qpdf", "--encrypt", "ReedTest", "ReedTestOwner", "256", "--", comic, locked], check=True)
    print(f"{os.path.getsize(locked):>12,}  {os.path.basename(locked)}")
    data = open(comic, "rb").read()
    cut = os.path.join(OUT, "Reed Test Comic TEST 50 (cut short).pdf")
    open(cut, "wb").write(data[: len(data) // 2])
    print(f"{os.path.getsize(cut):>12,}  {os.path.basename(cut)}")
    hand_pdf(os.path.join(OUT, "Reed Test Many Pages TEST 50.pdf"), "Reed Test Many Pages TEST 50",
             [(72, 108, b"0 g BT /F1 20 Tf 10 50 Td (%d) Tj ET" % i) for i in range(1, 2002)])
    bride = os.path.join(COMICS, "real", "Brides Diary 007 (Ajax-Farrell 1955).cbz")
    if os.path.exists(bride):
        pictures_pdf(bride, os.path.join(OUT, "Brides Diary 007 TEST 50.pdf"), "Brides Diary 007 TEST 50", height=3000)


if __name__ == "__main__":
    sys.exit(main())
