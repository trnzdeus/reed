#!/bin/bash
# Downloads the four public-domain test books (Jekyll & Hyde, The Call of the Wild, A Christmas Carol, Pride and
# Prejudice: the exact Gutenberg EPUBs and LibriVox MP3s the Mac's floors were measured with) into testdata/ (git-ignored),
# each checked against its SHA-256 in tools/public-books.tsv. For Claude Code cloud sessions before sync work, or a fresh
# Mac. Never Dawnshard (it never leaves the Mac). Not run by the GitHub jobs (minutes).
#
#   tools/fetch-public-books.sh            download what's missing or wrong (files already right are kept: no re-download)
#   tools/fetch-public-books.sh --check    only check the links: each URL answers and gives the expected size (no download);
#                                          archive.org files are also matched against archive.org's own SHA-1 list
#   tools/fetch-public-books.sh --verify   only check the local copies against the SHA-256s (no network)
#
# Needs: curl, shasum or sha256sum, python3 (for --check). Domains: www.gutenberg.org, gutenberg.pglaf.org,
# web.archive.org, archive.org, *.us.archive.org. ~640 MB.
# What it does NOT bring: the floors' derived inputs (testdata/<book>-aligner/: the app's exported loudness + the measured
# truth), which come from Reed on an emulator, not from a public source; see CLAUDE.md "Testing on devices".
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1
LIST=${REED_BOOKS_LIST:-tools/public-books.tsv}
DATA=${REED_TESTDATA:-testdata}   # both overridable, for testing this script itself
MODE=${1:-fetch}
sha() { if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }
ok=0; bad=0; got=0

if [ "$MODE" = --check ]; then
  tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
  while IFS=$'\t' read -r folder file sum bytes urls; do
    case "$folder" in \#*|"") continue;; esac
    pass=no
    for u in $urls; do
      size=$(curl -sIL --max-time 20 "$u" | tr -d '\r' | awk 'tolower($1)=="content-length:" {n=$2} END {print n}')
      if [ "$size" = "$bytes" ]; then pass=yes; break; fi
    done
    if [[ $urls == *archive.org/download/* ]] && [ $pass = yes ]; then  # also archive.org's SHA-1 (no download)
      item=$(echo "$urls" | sed -E 's#.*/download/([^/]+)/.*#\1#')
      [ -s "$tmp/$item.json" ] || curl -sL --max-time 60 "https://archive.org/metadata/$item/files" -o "$tmp/$item.json"
      if [ -f "testdata/$folder/$file" ]; then
        python3 -I - "$tmp/$item.json" "$file" "testdata/$folder/$file" <<'PY' || pass=no
import hashlib, json, sys
meta = {f["name"]: f for f in json.load(open(sys.argv[1]))["result"]}
f = meta.get(sys.argv[2])
sys.exit(0 if f and f.get("sha1") == hashlib.sha1(open(sys.argv[3], "rb").read()).hexdigest() else 1)
PY
      fi
    fi
    if [ $pass = yes ]; then ok=$((ok + 1)); else bad=$((bad + 1)); echo "LINK PROBLEM: $folder/$file ($urls)"; fi
  done < "$LIST"
  echo "Links: $ok answer with the right size, $bad problems."
  [ $bad = 0 ]; exit
fi

while IFS=$'\t' read -r folder file sum bytes urls; do
  case "$folder" in \#*|"") continue;; esac
  dest="$DATA/$folder/$file"
  if [ -f "$dest" ] && [ "$(sha "$dest")" = "$sum" ]; then ok=$((ok + 1)); continue; fi
  if [ "$MODE" = --verify ]; then bad=$((bad + 1)); echo "MISSING OR DIFFERENT: $dest"; continue; fi
  mkdir -p "$DATA/$folder"
  done_one=no
  for u in $urls; do
    # a source that already says it has a different size (e.g. a rebuilt EPUB) is skipped without downloading it
    size=$(curl -sIL --max-time 20 "$u" | tr -d '\r' | awk 'tolower($1)=="content-length:" {n=$2} END {print n}')
    if [ -n "$size" ] && [ "$size" != "$bytes" ]; then continue; fi
    if curl -fsSL --max-time 1800 --retry 3 -o "$dest.part" "$u" && [ "$(sha "$dest.part")" = "$sum" ]; then
      mv "$dest.part" "$dest"; done_one=yes; got=$((got + 1)); echo "got $dest"; break
    fi
    rm -f "$dest.part"
  done
  if [ $done_one = yes ]; then ok=$((ok + 1)); else bad=$((bad + 1)); echo "COULDN'T GET (no source matched the checksum): $dest"; fi
done < "$LIST"
echo "Public-domain books: $ok files right ($got downloaded now), $bad problems."
[ $bad = 0 ]
