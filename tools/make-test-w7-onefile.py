#!/usr/bin/env python3
"""W7 (Step 52d part 2): TEST 51 (made-up book, Kokoro narration, no copyright) as ONE MP3 without chapter markers, for
an import on the emulator: the case where the one-file chapter finder put breaks 14-40 s off (the pictures' read words
aren't counted). Its title is changed so it never equals the per-chapter TEST 51 copy in the library:

    python3 -I tools/make-test-w7-onefile.py OUT_DIR

Writes "Reed Test Pictures TEST W7 one file.mp3" (64 kb/s mono, from testdata/ocr-51/clean/audio.wav), the EPUB with its
title "Reed Test Pictures TEST W7 one file", and truth.tsv (each chapter's first word, ms; from pieces.tsv).
"""
import csv, os, re, subprocess, sys, zipfile

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out = sys.argv[1]
title = "Reed Test Pictures TEST W7 one file"
src = os.path.join(root, "testdata/ocr-51")
os.makedirs(out, exist_ok=True)
subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", os.path.join(src, "clean/audio.wav"), "-ac", "1",
                "-c:a", "libmp3lame", "-b:a", "64k", "-metadata", f"title={title}", os.path.join(out, f"{title}.mp3")], check=True)

with zipfile.ZipFile(os.path.join(src, "Reed Test Pictures TEST 51.epub")) as zin, \
        zipfile.ZipFile(os.path.join(out, f"{title}.epub"), "w") as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        if item.filename.endswith(".opf"):
            data = re.sub(rb"<dc:title([^>]*)>[^<]*</dc:title>", b"<dc:title\\1>" + title.encode() + b"</dc:title>", data)
            # A new identifier: Reed knows a book again by it (the per-chapter TEST 51 copy has the original one)
            data = re.sub(rb"(<dc:identifier[^>]*>)[^<]*(</dc:identifier>)", rb"\1urn:uuid:7e57a7a7-0007-4000-8000-00000000w701\2", data)
        zout.writestr(item, data, compress_type=zipfile.ZIP_STORED if item.filename == "mimetype" else zipfile.ZIP_DEFLATED)

rows = list(csv.DictReader(open(os.path.join(src, "clean/pieces.tsv")), delimiter="\t"))
with open(os.path.join(out, "truth.tsv"), "w") as f:
    f.write("chapter\tstart_ms\n")
    n = 0
    for row in rows:
        if row["kind"] == "text" and row["text"].startswith("Chapter "):
            n += 1
            f.write(f"{n}\t{row['start_ms']}\n")
print(f"{title}: one MP3, {n} chapters in truth.tsv")
