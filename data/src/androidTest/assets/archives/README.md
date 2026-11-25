# Comic-archive test files (Step 49)

Tiny files for the tests of CBR / CB7 / CBT import (`ArchiveImportTest`, `RarHeadTest`). Each is a few KB.

- `tiny-*`: made up by `python3 tools/make-test-archives.py tiny data/src/androidTest/assets/archives --rar <rar>`
  (7-Zip 26.06, RARLAB rar 7.23 used only to make them, Python's tarfile). The pages are small solid-colour PNGs made by
  the script; nothing copyrighted. Four pages in `a/` and `b/` (natural order a/p1, a/p2, a/p10, b/p1), junk around them
  (`__MACOSX/`, `Thumbs.db`, a hidden file, a text file) and a ComicInfo.xml.
  - `tiny-bomb.cb7`: one "page" of 200 MB of zeros that packs to 30 KB (must stop as too big).
  - `tiny-escape.cbt`: `../escape.png`, `/abs/escape.png`, a symlink and a hard link beside one real page.
  - `tiny-split.part1.rar` / `.part2.rar`: one comic split in two (RAR5).
  - `tiny-really-zip.cbr` is a zip; `tiny-really-rar.cbz` is RAR5 (the bytes win over the name).
  - `*locked*`: password "ReedTest" (`-locked-headers` also hides the file list).
- `rar4-*`: RAR4 files from libarchive 3.8.11's own tests (`libarchive/test/*.rar.uu`, decoded), under libarchive's
  BSD 2-Clause licence (app/src/main/assets/licenses/libarchive-BSD-2-Clause.txt). RARLAB's rar 7 can no longer make
  RAR4 files. `rar4-rar.rar` holds text files only (so: "No pages found"); `_encryption_data` has locked contents,
  `_encryption_header` a locked file list, `_multivolume_single_file.part1.rar` is the first of several parts.
- `tiny-*.pdf` (Step 50): made by `tools/make-test-pdfs.py` (written by hand, vector only, nothing copyrighted):
  `tiny-vector.pdf` (3 pages of fine lines and text), `tiny-mixed.pdf` (a comic page, a landscape spread, a small square
  page, a comic page), `tiny-locked.pdf` (tiny-vector with password "ReedTest", qpdf AES-256), `tiny-cut.pdf` (the
  first half of tiny-mixed's bytes). The 2,001-page PDF is made in the test itself (Android's PdfDocument).
- `tiny-dotslash.*`, `tiny-only-junk.cbt`, `tiny-fake-pictures.cbz` (fix step after the comics timing session,
  25 Nov 2026): made by `python3 tools/make-test-archives.py names data/src/androidTest/assets/archives` (no rar
  needed). The same layout as `tiny-*` with the names odd archivers write: the CBT with `tar -cf x.cbt .` (every name
  "./…"); the CBZ and the CBR (RAR5, every file stored, written by the script itself) with "./" names, one ".\\b\\p1.png"
  and one "./a//p10.png"; the CB7 with "./" names (renamed inside with `7zz rn`). `tiny-only-junk.cbt` holds only junk;
  `tiny-fake-pictures.cbz` two "pictures" that aren't (both must say "No pages found in this comic.").
