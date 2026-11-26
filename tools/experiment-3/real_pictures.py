#!/usr/bin/env python3
"""Experiment 3 (Terry's change 3): OCR on every picture of the real test books (local copies, read only).

    tools/experiment-3/.venv/bin/python -I tools/experiment-3/real_pictures.py
Copies each picture referenced by a chapter out of the EPUB (the EPUB is opened read only and never changed) into
tools/experiment-3/work/real/<book>/, runs B (PaddleOCR) and C (Tesseract best) on it, and writes
work/real/found.json: per picture its chapter file, its alt text and caption, and each engine's lines.
Dawnshard: its TEST copy (testdata/dawnshard-mp3-test.epub, same pictures), never the original.
"""
import io
import json
import os
import posixpath
import re
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import engines  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
BOOKS = {
    "jekyll": "testdata/jekyll/jekyll-gutenberg.epub",
    "carol": "testdata/christmas-carol/christmas-carol-gutenberg.epub",
    "cotw": "testdata/call-of-the-wild/call-of-the-wild-gutenberg.epub",
    "pp": "testdata/pride-and-prejudice/pride-and-prejudice-gutenberg.epub",
    "dawnshard": "testdata/dawnshard-mp3-test.epub",
}


def pictures(epub):
    """[(chapter file, picture path in the zip, alt, caption)] in reading order (spine order, then page order)."""
    with zipfile.ZipFile(epub) as z:
        opf = next(n for n in z.namelist() if n.endswith(".opf"))
        base = posixpath.dirname(opf)
        o = z.read(opf).decode("utf-8", "replace")
        items = dict(re.findall(r'<item\b[^>]*?id="([^"]+)"[^>]*?href="([^"]+)"', o))
        items.update({i: h for h, i in re.findall(r'<item\b[^>]*?href="([^"]+)"[^>]*?id="([^"]+)"', o)})
        spine = re.findall(r'<itemref\b[^>]*idref="([^"]+)"', o)
        out = []
        for sid in spine:
            href = posixpath.normpath(posixpath.join(base, items[sid].split("#")[0]))
            html = z.read(href).decode("utf-8", "replace")
            for m in re.finditer(r"<(?:img|image)\b[^>]*>", html):
                tag = m.group(0)
                src = re.search(r'(?:src|xlink:href|href)="([^"]+)"', tag)
                if not src:
                    continue
                alt = re.search(r'alt="([^"]*)"', tag)
                after = html[m.end(): m.end() + 1500]
                cap = re.search(r"<figcaption[^>]*>(.*?)</figcaption>|class=\"caption\"[^>]*>(.*?)</", after, re.S)
                cap = re.sub(r"<[^>]+>|\s+", " ", (cap.group(1) or cap.group(2))).strip() if cap else ""
                path = posixpath.normpath(posixpath.join(posixpath.dirname(href), src.group(1)))
                out.append((href, path, alt.group(1) if alt else "", cap))
        return out


def main():
    B, C = engines.Paddle(), engines.Tesseract("tessdata_best")
    found = []
    for book, rel in BOOKS.items():
        epub = os.path.join(ROOT, rel)
        d = os.path.join(HERE, "work/real", book)
        os.makedirs(d, exist_ok=True)
        pics = pictures(epub)
        with zipfile.ZipFile(epub) as z:
            for i, (ch, path, alt, cap) in enumerate(pics):
                name = f"{i:03d}-{posixpath.basename(path)}"
                local = os.path.join(d, name)
                with open(local, "wb") as f:
                    f.write(z.read(path))
                if name.lower().endswith(".svg"):
                    continue
                rb, rc = B.run(local), C.run(local)
                found.append({"book": book, "chapter": ch, "picture": path, "file": local, "alt": alt, "caption": cap,
                              "B": [{"text": l["text"], "conf": round(l["conf"], 3), "box": l["box"]} for l in rb],
                              "C": [{"text": l["text"], "conf": round(l["conf"], 3), "box": l["box"]} for l in rc]})
                print(f"{book:9} {name[:40]:40} alt={alt[:30]!r:32} B: {' | '.join(l['text'] for l in rb)[:70]!r}  "
                      f"C: {' | '.join(l['text'] for l in rc)[:50]!r}")
    json.dump(found, open(os.path.join(HERE, "work/real/found.json"), "w"), indent=1)


if __name__ == "__main__":
    main()
