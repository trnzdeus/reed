#!/usr/bin/env python3
"""Makes Step 49's comic-archive test files (CBR, CB7, CBT; good and bad ones).

    python3 tools/make-test-archives.py comics  [--rar PATH]   # testdata/comics/: Reed Test Comic as CB7 (solid and
                                                                 # not), CBT and CBR (RAR5), and the bad copies
    python3 tools/make-test-archives.py tiny DIR [--rar PATH]   # tiny made-up files for the tests (committed)

Needs 7-Zip (`brew install sevenzip`, the `7zz` command) and, for RAR files, RARLAB's `rar` (only to MAKE test files;
Reed never ships it: --rar PATH or $RAR). rar 7 can't make RAR4 any more: RAR4 test files are libarchive's own
(data/src/androidTest/assets/archives/README.md) and the real Atomic War #3 (docs/test-material.md).
"""
import io
import os
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile
import zipfile
import zlib

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))


def run(*args, cwd=None):
    subprocess.run(list(args), cwd=cwd, check=True, stdout=subprocess.DEVNULL)


def png(w, h, shade):
    """A small solid PNG (a real picture, so Reed's header check accepts it)."""
    raw = b"".join(b"\x00" + bytes([shade, 255 - shade, 128]) * w for _ in range(h))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


COMIC_INFO = """<?xml version="1.0" encoding="utf-8"?>
<ComicInfo><Title>Tiny Archive</Title><Series>Reed Test Archive</Series><Number>2</Number><Writer>R. Tester</Writer>
<Pages><Page Image="1" Bookmark="Middle"/></Pages></ComicInfo>
"""


def tiny_pages(d):
    """Pages in nested folders with junk around them: natural order across folders must give p1, p2, p10, b/p1."""
    os.makedirs(os.path.join(d, "a"), exist_ok=True)
    os.makedirs(os.path.join(d, "b"), exist_ok=True)
    os.makedirs(os.path.join(d, "__MACOSX", "a"), exist_ok=True)
    for name, shade in [("a/p1.png", 10), ("a/p2.png", 60), ("a/p10.png", 110), ("b/p1.png", 160)]:
        open(os.path.join(d, name), "wb").write(png(8, 12, shade))
    open(os.path.join(d, "__MACOSX/a/._p1.png"), "wb").write(b"junk")
    open(os.path.join(d, "a/Thumbs.db"), "wb").write(b"junk")
    open(os.path.join(d, ".hidden.png"), "wb").write(png(4, 4, 200))
    open(os.path.join(d, "notes.txt"), "w").write("not a page")
    open(os.path.join(d, "ComicInfo.xml"), "w").write(COMIC_INFO)


def seven(out, src_dir, *opts):
    if os.path.exists(out):
        os.remove(out)
    run("7zz", "a", "-t7z", *opts, out, ".", cwd=src_dir)


def rar(rar_tool, out, src_dir, *opts):
    if os.path.exists(out):
        os.remove(out)
    run(rar_tool, "a", "-r", "-idq", "-ep1", *opts, out, ".", cwd=src_dir)


def tar(out, src_dir):
    with tarfile.open(out, "w", format=tarfile.USTAR_FORMAT) as t:
        for base, dirs, files in sorted(os.walk(src_dir)):
            dirs.sort()
            for f in sorted(files):
                p = os.path.join(base, f)
                t.add(p, arcname=os.path.relpath(p, src_dir))


def truncate(src, out):
    data = open(src, "rb").read()
    open(out, "wb").write(data[: len(data) // 2])


def tar_escape(out):
    """A tar trying to write outside its folder: "../", an absolute name, a symlink and a hard link (and one real page)."""
    page = png(8, 12, 90)
    with tarfile.open(out, "w", format=tarfile.GNU_FORMAT) as t:
        def add(name, data):
            info = tarfile.TarInfo(name)
            info.size = len(data)
            t.addfile(info, io.BytesIO(data))
        add("p1.png", page)
        add("../escape.png", page)
        add("/abs/escape.png", page)
        link = tarfile.TarInfo("link.png"); link.type = tarfile.SYMTYPE; link.linkname = "/etc/hosts"; t.addfile(link)
        hard = tarfile.TarInfo("hard.png"); hard.type = tarfile.LNKTYPE; hard.linkname = "p1.png"; t.addfile(hard)


def bomb(out, work):
    """A 7z with one "page" of 200 MB of zeros (a real PNG header in front) that packs to a few dozen KB."""
    d = os.path.join(work, "bomb")
    os.makedirs(d, exist_ok=True)
    with open(os.path.join(d, "page1.png"), "wb") as f:
        f.write(png(8, 8, 1))
        zero = b"\x00" * (1 << 20)
        for _ in range(200):
            f.write(zero)
    seven(out, d, "-mx=9")


def make_tiny(out_dir, rar_tool):
    os.makedirs(out_dir, exist_ok=True)
    work = tempfile.mkdtemp()
    try:
        src = os.path.join(work, "src")
        tiny_pages(src)
        seven(os.path.join(out_dir, "tiny-solid.cb7"), src, "-ms=on")
        seven(os.path.join(out_dir, "tiny-not-solid.cb7"), src, "-ms=off")
        tar(os.path.join(out_dir, "tiny.cbt"), src)
        seven(os.path.join(out_dir, "tiny-locked.cb7"), src, "-pReedTest", "-mhe=on")
        truncate(os.path.join(out_dir, "tiny-solid.cb7"), os.path.join(out_dir, "tiny-damaged.cb7"))
        tar_escape(os.path.join(out_dir, "tiny-escape.cbt"))
        bomb(os.path.join(out_dir, "tiny-bomb.cb7"), work)
        empty = os.path.join(work, "empty")
        os.makedirs(empty)
        open(os.path.join(empty, "readme.txt"), "w").write("no pictures here")
        seven(os.path.join(out_dir, "tiny-empty.cb7"), empty)
        # a zip called .cbr (the bytes win: it's read as a CBZ)
        with zipfile.ZipFile(os.path.join(out_dir, "tiny-really-zip.cbr"), "w") as z:
            for base, _, files in os.walk(src):
                for f in files:
                    p = os.path.join(base, f)
                    z.write(p, os.path.relpath(p, src))
        if rar_tool:
            rar(rar_tool, os.path.join(out_dir, "tiny-rar5.cbr"), src, "-ma5")
            rar(rar_tool, os.path.join(out_dir, "tiny-rar5-solid.cbr"), src, "-ma5", "-s")
            rar(rar_tool, os.path.join(out_dir, "tiny-rar5-locked.cbr"), src, "-ma5", "-pReedTest")
            rar(rar_tool, os.path.join(out_dir, "tiny-rar5-locked-headers.cbr"), src, "-ma5", "-hpReedTest")
            shutil.copy(os.path.join(out_dir, "tiny-rar5.cbr"), os.path.join(out_dir, "tiny-really-rar.cbz"))
            truncate(os.path.join(out_dir, "tiny-rar5.cbr"), os.path.join(out_dir, "tiny-rar5-damaged.cbr"))
            # split into parts: pages that don't compress (random bytes after a PNG header) so 2 parts are needed
            big = os.path.join(work, "big")
            os.makedirs(big)
            with open(os.path.join(big, "p1.png"), "wb") as f:
                f.write(png(8, 8, 3) + os.urandom(40_000))
            for p in os.listdir(out_dir):
                if p.startswith("tiny-split"):
                    os.remove(os.path.join(out_dir, p))
            run(rar_tool, "a", "-idq", "-ma5", "-v25k", "-m0", os.path.join(out_dir, "tiny-split.rar"), "p1.png", cwd=big)
    finally:
        shutil.rmtree(work)
    for f in sorted(os.listdir(out_dir)):
        print(f"{os.path.getsize(os.path.join(out_dir, f)):>10,}  {f}")


def make_comics(rar_tool):
    """The real-size copies of Reed Test Comic (24 pages) for the emulator, in testdata/comics/ (never committed)."""
    comics = os.path.join(ROOT, "testdata", "comics")
    cbz = os.path.join(comics, "Reed Test Comic.cbz")
    if not os.path.exists(cbz):
        sys.exit("Make Reed Test Comic first: python3 tools/make-test-comic.py")
    work = tempfile.mkdtemp()
    try:
        src = os.path.join(work, "Reed Test Comic")
        with zipfile.ZipFile(cbz) as z:
            z.extractall(src)
        seven(os.path.join(comics, "Reed Test Comic (solid).cb7"), src, "-ms=on")
        seven(os.path.join(comics, "Reed Test Comic (not solid).cb7"), src, "-ms=off")
        tar(os.path.join(comics, "Reed Test Comic.cbt"), src)
        bad = os.path.join(comics, "bad")
        os.makedirs(bad, exist_ok=True)
        seven(os.path.join(bad, "Reed Test Comic (locked).cb7"), src, "-pReedTest", "-mhe=on")
        truncate(os.path.join(comics, "Reed Test Comic (solid).cb7"), os.path.join(bad, "Reed Test Comic (cut short).cb7"))
        if rar_tool:
            rar(rar_tool, os.path.join(comics, "Reed Test Comic (RAR5).cbr"), src, "-ma5", "-s")
            rar(rar_tool, os.path.join(bad, "Reed Test Comic (locked).cbr"), src, "-ma5", "-pReedTest")
            for p in os.listdir(bad):
                if ".part" in p:
                    os.remove(os.path.join(bad, p))
            run(rar_tool, "a", "-r", "-idq", "-ep1", "-ma5", "-v500k", "-m0", os.path.join(bad, "Reed Test Comic (split).rar"), ".", cwd=src)
    finally:
        shutil.rmtree(work)
    for base, _, files in os.walk(comics):
        for f in sorted(files):
            if f.endswith((".cb7", ".cbt", ".cbr", ".rar")):
                p = os.path.join(base, f)
                print(f"{os.path.getsize(p):>12,}  {os.path.relpath(p, comics)}")


def main():
    args = sys.argv[1:]
    rar_tool = os.environ.get("RAR")
    if "--rar" in args:
        i = args.index("--rar")
        rar_tool = args[i + 1]
        del args[i:i + 2]
    if not shutil.which("7zz"):
        sys.exit("Needs 7-Zip: brew install sevenzip")
    if args[:1] == ["tiny"] and len(args) == 2:
        make_tiny(os.path.abspath(args[1]), rar_tool)
    elif args[:1] == ["comics"]:
        make_comics(rar_tool)
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == "__main__":
    main()
