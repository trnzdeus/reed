#!/bin/bash
# Step 45: a read-only fingerprint of Reed's data on the emulator (never changes anything there).
#   tools/landmarks/fingerprint.sh <out folder>
# Copies Reed's database (with its WAL) off the emulator via run-as, then prints, per table, its row count and a checksum
# of its rows, plus Dawnshard's place, speed, bookmarks, highlights (with notes), Timing and "Narrator is here"
# corrections in full. The copy stays in <out folder> (outside git); compare two runs with diff.
set -euo pipefail
OUT=${1:?out folder}
APP=com.trnzdeus.reed
export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"
export ANDROID_SERIAL=${ANDROID_SERIAL:-emulator-5554}
mkdir -p "$OUT"
for f in reed.db reed.db-wal reed.db-shm; do
  adb exec-out run-as $APP cat databases/$f > "$OUT/$f" 2>/dev/null || rm -f "$OUT/$f"
done
DB="$OUT/reed.db"
{
  for t in $(sqlite3 "$DB" "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata','room_master_table') ORDER BY name"); do
    n=$(sqlite3 "$DB" "SELECT COUNT(*) FROM \`$t\`")
    sum=$(sqlite3 "$DB" "SELECT * FROM \`$t\` ORDER BY 1,2,3" 2>/dev/null | shasum -a 256 | cut -c1-16)
    echo "table $t rows=$n sha=$sum"
  done
  echo "-- the books"
  sqlite3 "$DB" "SELECT id, title, bookmark_chapter, bookmark_sentence, audio_file_index, audio_position_ms FROM books ORDER BY id"
  echo "-- reading settings (speed, Timing)"
  sqlite3 "$DB" "SELECT * FROM reader_settings"
  sqlite3 "$DB" "SELECT * FROM output_profiles"
  echo "-- bookmarks, highlights (notes), corrections"
  sqlite3 "$DB" "SELECT * FROM bookmarks ORDER BY id"
  sqlite3 "$DB" "SELECT * FROM highlights ORDER BY id"
  sqlite3 "$DB" "SELECT id, book_id, chapter, sentence, audio_ms, source, created_at FROM landmarks ORDER BY id"
  echo "-- word index"
  sqlite3 "$DB" "SELECT book_id, COUNT(*) FROM word_index GROUP BY book_id"
  echo "-- synced chapters (engine, landmark version)"
  sqlite3 "$DB" "SELECT * FROM synced_chapters ORDER BY book_id, audio_chapter" 2>/dev/null | cut -c1-200
} > "$OUT/fingerprint.txt"
cat "$OUT/fingerprint.txt" | grep -E '^table|^--' | head -40
