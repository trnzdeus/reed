#!/usr/bin/env python3
"""Makes Step 49's comic-archive test files (CBR, CB7, CBT; good and bad ones).

    python3 tools/make-test-archives.py comics  [--rar PATH]   # testdata/comics/: Reed Test Comic as CB7 (solid and
                                                                 # not), CBT and CBR (RAR5), and the bad copies
    python3 tools/make-test-archives.py tiny DIR [--rar PATH]   # tiny made-up files for the tests (committed)
    python3 tools/make-test-archives.py names DIR               # the fix step's oddly named copies ("./", "\\", "//")
                                                                 # and a junk-only one (no rar needed: RAR5 by hand)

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


def vint(n):
    """RAR5's variable-length number: 7 bits a byte, low first, top bit = more."""
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        out.append(b | (0x80 if n else 0))
        if not n:
            return bytes(out)


def rar5_header(body):
    """CRC32 (of size + body), size (vint), body (type, flags, ...)."""
    size = vint(len(body))
    return struct.pack("<I", zlib.crc32(size + body) & 0xFFFFFFFF) + size + body


def rar5_stored(out, files):
    """A RAR5 file written by hand, every file stored (no compression), names exactly as given: [files] = (name, bytes).
    Only for test files whose names RARLAB's rar would tidy up ("./a/p1.png"); libarchive reads it like any RAR5."""
    data = bytearray(b"Rar!\x1a\x07\x01\x00")
    data += rar5_header(vint(1) + vint(0) + vint(0))  # main header: type 1, no flags, archive flags 0
    for name, content in files:
        n = name.encode()
        body = (vint(2) + vint(0x02) + vint(len(content))  # file header, data area present, data size
                + vint(0x04) + vint(len(content)) + vint(0o100644)  # file flags: CRC32 present; unpacked size; Unix mode (regular file)
                + struct.pack("<I", zlib.crc32(content) & 0xFFFFFFFF)
                + vint(0) + vint(1) + vint(len(n)) + n)  # compression: version 0, stored; host OS Unix; name
        data += rar5_header(body) + content
    data += rar5_header(vint(5) + vint(0) + vint(0))  # end of archive
    open(out, "wb").write(data)


def make_names(out_dir):
    """Fix step (25 Nov 2026): tiny_pages' layout with the names odd archivers write, in every format, and a comic that
    is all junk. Each must give the same 4 pages (a/p1, a/p2, a/p10, b/p1) and its ComicInfo, or "No pages found"."""
    os.makedirs(out_dir, exist_ok=True)
    work = tempfile.mkdtemp()
    try:
        src = os.path.join(work, "src")
        tiny_pages(src)
        files = []
        for base, dirs, fs in sorted(os.walk(src)):
            dirs.sort()
            for f in sorted(fs):
                p = os.path.join(base, f)
                files.append((os.path.relpath(p, src), open(p, "rb").read()))
        # 1. tar made the common way: `tar -cf x.cbt .` (every name starts with "./")
        cbt = os.path.join(out_dir, "tiny-dotslash.cbt")
        run("tar", "-cf", cbt, ".", cwd=src)
        # 2. zip: "./" names, one with "\\" and one with "//"
        def odd(name):
            name = "./" + name
            if name == "./b/p1.png":
                return ".\\b\\p1.png"
            if name == "./a/p10.png":
                return "./a//p10.png"
            return name
        with zipfile.ZipFile(os.path.join(out_dir, "tiny-dotslash.cbz"), "w") as z:
            for name, content in files:
                z.writestr(odd(name), content)
        # 3. RAR5 (by hand, stored) with the same names
        rar5_stored(os.path.join(out_dir, "tiny-dotslash.cbr"), [(odd(n), c) for n, c in files])
        # 4. 7z: 7-Zip tidies names when adding, so they're renamed inside afterwards
        cb7 = os.path.join(out_dir, "tiny-dotslash.cb7")
        seven(cb7, src, "-ms=on")
        for name, _ in files:
            run("7zz", "rn", cb7, name, "./" + name)
        # 5. only junk (no picture Reed shows): "No pages found in this comic."
        junk = os.path.join(work, "junk")
        os.makedirs(os.path.join(junk, "__MACOSX"))
        open(os.path.join(junk, "__MACOSX", "._p1.png"), "wb").write(png(4, 4, 5))
        open(os.path.join(junk, ".hidden.png"), "wb").write(png(4, 4, 200))
        open(os.path.join(junk, "Thumbs.db"), "wb").write(b"junk")
        open(os.path.join(junk, "notes.txt"), "w").write("not a page")
        run("tar", "-cf", os.path.join(out_dir, "tiny-only-junk.cbt"), ".", cwd=junk)
        # 6. a "picture" that isn't one (counted at first, refused when its header is read): no empty book
        with zipfile.ZipFile(os.path.join(out_dir, "tiny-fake-pictures.cbz"), "w") as z:
            z.writestr("p1.png", b"not really a png")
            z.writestr("p2.jpg", b"nor a jpeg")
    finally:
        shutil.rmtree(work)
    for f in sorted(os.listdir(out_dir)):
        if f.startswith(("tiny-dotslash", "tiny-only-junk", "tiny-fake")):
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
    elif args[:1] == ["names"] and len(args) == 2:
        make_names(os.path.abspath(args[1]))
    elif args[:1] == ["comics"]:
        make_comics(rar_tool)
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == "__main__":
    main()
