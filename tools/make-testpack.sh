#!/bin/bash
# Builds the test pack (Mac only, from testdata/): what cloud sessions and GitHub Actions need for the floors and TEST 51,
# made ONLY from public-domain books and our own synthetic material. Never Dawnshard: the folders are listed by name
# below and nothing else is ever packed.
#
#   tools/make-testpack.sh OUT_DIR        writes OUT_DIR/*.tar.gz + SHA256SUMS + testpack-version.txt
#   then (once per pack version): gh release create testpack-v<N> OUT_DIR/* --title ... --notes ...
#
# Pack version (PACK) goes up whenever the pack's contents change; FORMAT goes up when the aligner folders' format changes
# (the floors check it: RealBookAlignmentTest.ALIGNER_FORMAT). Every file stays under 50 MB.
set -euo pipefail
cd "$(dirname "$0")/.."
PACK=1
FORMAT=1
out=${1:?output folder}
mkdir -p "$out"
# the four public-domain floors' aligner folders: only what RealBookAlignmentTest reads (no audio16k: ~1 GB, Mac only)
for d in jekyll-aligner cotw-aligner carol-aligner pp-aligner; do
  (cd testdata && ls "$d"/chapters.tsv "$d"/c[0-9]*.f32 "$d"/c[0-9]*.tsv "$d"/truth.tsv "$d"/words.tsv 2>/dev/null) > "$out/$d.list"
  tar czf "$out/$d.tar.gz" -C testdata -T "$out/$d.list"
  rm "$out/$d.list"
done
# TEST 51: our own synthetic book (made-up text and pictures, Kokoro's narration), its answer key and narration
tar czf "$out/ocr-51.tar.gz" -C testdata ocr-51/key.json ocr-51/narration.json ocr-51/chapters.json ocr-51/pictures \
  ocr-51/clean ocr-51/messy "ocr-51/Reed Test Pictures TEST 51.epub"
printf "pack=%s\nformat=%s\nmade=%s\n" "$PACK" "$FORMAT" "$(date +%Y-%m-%d)" > "$out/testpack-version.txt"
(cd "$out" && shasum -a 256 *.tar.gz testpack-version.txt > SHA256SUMS)
for f in "$out"/*; do
  s=$(stat -f %z "$f" 2>/dev/null || stat -c %s "$f")
  [ "$s" -lt 52428800 ] || { echo "TOO BIG (over 50 MB): $f" >&2; exit 1; }
done
ls -la "$out"
