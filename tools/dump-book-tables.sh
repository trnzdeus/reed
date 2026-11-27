#!/bin/bash
# Step 52: dumps one book's sync data from Reed on the emulator, READ-ONLY, so two dumps can be compared byte for byte
# (e.g. Dawnshard before and after a new build: its sync map must not change).
#
#   tools/dump-book-tables.sh "Dawnshard: From the Stormlight Archive" OUT.tsv
#
# Copies Reed's database files (reed.db + its -wal/-shm) out of the emulator into a temporary folder on the Mac with
# `run-as … cat` and reads THAT copy with sqlite3. Reed's own database is never opened for writing or changed.
# Tables: sync_map, sync_clauses, word_timings, word_pieces (without its timestamps), auto_landmarks, landmarks,
# narrator_habits, synced_chapters (without synced_at / timings). Rows sorted, so equal data gives equal files.
set -euo pipefail
title=${1:?book title}; out=${2:?output file}
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
APP=com.trnzdeus.reed
# the emulator only, never a real phone (tools/emulator-serial.sh)
ANDROID_SERIAL=$("$(dirname "$0")/emulator-serial.sh") || exit 2
export ANDROID_SERIAL
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
for f in reed.db reed.db-wal reed.db-shm; do
  adb exec-out run-as "$APP" cat "databases/$f" > "$tmp/$f" 2>/dev/null || rm -f "$tmp/$f"
done
[ -s "$tmp/reed.db" ] || { echo "Couldn't copy Reed's database" >&2; exit 1; }
q() { sqlite3 -readonly -separator $'\t' "$tmp/reed.db" "$1"; }
id=$(q "SELECT id FROM books WHERE title = '$(printf "%s" "$title" | sed "s/'/''/g")'")
[ -n "$id" ] || { echo "No book titled '$title'" >&2; exit 1; }
{
  echo "# book $title ($id)"
  for spec in \
    "sync_map|chapter, sentence, start_ms, aligned_ms" \
    "sync_clauses|*" \
    "word_timings|*" \
    "word_pieces|audio_chapter, start_ms, end_ms, words, failed" \
    "auto_landmarks|*" \
    "landmarks|*" \
    "narrator_habits|*" \
    "synced_chapters|audio_chapter, start_ms, end_ms, engine_version, sentence_count, first_chapter, first_sentence, end_chapter, end_sentence, words, landmark_version, word_version, start_version"; do
    t=${spec%%|*}; cols=${spec#*|}
    echo "## $t"
    q "SELECT $cols FROM $t WHERE book_id = '$id' ORDER BY 1, 2, 3" 2>/dev/null | LC_ALL=C sort || echo "(no such table/columns)"
  done
} > "$out"
echo "$out: $(wc -l < "$out") lines, $(q "SELECT COUNT(*) FROM sync_map WHERE book_id = '$id'") sync map rows"
