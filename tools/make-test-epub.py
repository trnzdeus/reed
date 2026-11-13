#!/usr/bin/env python3
"""Step 39 test material: a copy of an EPUB that can never be confused with the original.

    python3 -I tools/make-test-epub.py <original.epub> <copy.epub> "<new title>"

Changes only the title (OPF dc:title and the NCX docTitle) and every identifier that names the book (the OPF's uuid
identifiers and the NCX dtb:uid get one new UUID; ISBN and ASIN are removed), so Reed's duplicate check treats it as a
different book. Everything else is copied byte for byte; `mimetype` stays first and uncompressed (the EPUB rule).
The copy goes in testdata/ (git-ignored): it's the owner's book and must never be committed.
"""
import re
import sys
import uuid
import zipfile

src, dst, title = sys.argv[1], sys.argv[2], sys.argv[3]
new_id = str(uuid.uuid4())
with zipfile.ZipFile(src) as zin:
    old_id = None
    opf_name = next(n for n in zin.namelist() if n.endswith(".opf"))
    opf = zin.read(opf_name).decode("utf-8")
    m = re.search(r'unique-identifier="([^"]+)"', opf)
    if m:
        old_id = re.search(r'<dc:identifier[^>]*id="%s"[^>]*>(.*?)</dc:identifier>' % re.escape(m.group(1)), opf).group(1)
    with zipfile.ZipFile(dst, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            if info.filename == opf_name:
                text = re.sub(r"(<dc:title[^>]*>).*?(</dc:title>)", lambda g: g.group(1) + title + g.group(2), opf, count=1)
                text = re.sub(r'(<dc:identifier[^>]*scheme="(?:ISBN|MOBI-ASIN)"[^>]*>).*?</dc:identifier>\s*', "", text)
                if old_id:
                    text = text.replace(old_id, new_id)
                data = text.encode("utf-8")
            elif info.filename.endswith(".ncx"):
                text = data.decode("utf-8")
                text = re.sub(r"(<docTitle>\s*<text>).*?(</text>)", lambda g: g.group(1) + title + g.group(2), text, count=1, flags=re.S)
                if old_id:
                    text = text.replace(old_id, new_id)
                data = text.encode("utf-8")
            compress = zipfile.ZIP_STORED if info.filename == "mimetype" else zipfile.ZIP_DEFLATED
            zout.writestr(info, data, compress_type=compress)
print(f"{dst}: title \"{title}\", identifier {old_id} → {new_id}")
