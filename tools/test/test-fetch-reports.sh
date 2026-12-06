#!/bin/bash
# Tests of tools/fetch-reports.sh with a fake adb (tools/test/fake-adb.sh): nothing touches a phone. ~1 s.
#   tools/test/test-fetch-reports.sh
set -u
cd "$(dirname "$0")/../.." || exit 1
export FAKE_ADB_DIR; FAKE_ADB_DIR=$(mktemp -d)
export REED_FAKE_ADB="$PWD/tools/test/fake-adb.sh"
export REED_REPORTS_DIR="$FAKE_ADB_DIR/out"
mkdir -p "$FAKE_ADB_DIR/download"
PASS=0; FAIL=0
check() { local what=$1; shift; if "$@"; then PASS=$((PASS + 1)); echo "PASS  $what"; else FAIL=$((FAIL + 1)); echo "FAIL  $what"; fi; }
run() { tools/fetch-reports.sh > "$FAKE_ADB_DIR/last" 2>&1; echo $? > "$FAKE_ADB_DIR/code"; }
said() { grep -q "$1" "$FAKE_ADB_DIR/last"; }
code() { [ "$(cat "$FAKE_ADB_DIR/code")" = "$1" ]; }

# A small export like Reed's (made-up numbers, no book text)
mk() {
  local z=$1 t; t=$(mktemp -d)
  cat > "$t/about.json" <<'J'
{"format": 1, "device_model": "Xiaomi Fake", "android": "12", "sdk": 31, "reed_version": "0.52.2", "reed_code": 5202, "created_at": 1765000000000, "reports": 1, "books": 1}
J
  cat > "$t/report-3.json" <<'J'
{"id": 3, "book_id": "b1", "book_title": "A Test Book TEST W10", "section": 7, "audio_chapter": 6, "audio_ms": 5045000, "sentence_chapter": 4, "sentence": 112, "created_at": 1765000000000, "updated_at": 1765000001000, "choice": "ahead", "note": "", "tried": "listen,resync", "repaired_from": null, "repaired_to": null, "starts_moved": 0, "outcome": "nothing", "status": "still_wrong", "log_file": "log-1.tsv"}
J
  printf '# book_id\tb1\nid\tat_ms\tkind\tdata\n1\t1765000000000\tpairing\taudio_ch=6;kind=2;best=7;score=0.91;second=3;second_score=0.2;heard_words=40;section=7\n2\t1765000000100\tjump\tfrom_ms=5000000;to_ms=5040000;to_ch=4;to_s=100\n' > "$t/log-1.tsv"
  (cd "$t" && zip -q "$z" about.json report-3.json log-1.tsv)
  rm -rf "$t"
}

check "script parses" bash -n tools/fetch-reports.sh
run
check "no device: refuses" code 2
check "  and says why" said "No phone found"

printf 'emulator-5554\tdevice\n' > "$FAKE_ADB_DIR/devices"; run
check "only an emulator: refuses" code 2
check "  and says why" said "No phone found"
printf 'ABC123\tdevice\n' > "$FAKE_ADB_DIR/devices"; echo 1 > "$FAKE_ADB_DIR/qemu-ABC123"; run
check "an emulator with another serial (qemu = 1): refuses" code 2
rm -f "$FAKE_ADB_DIR/qemu-ABC123"
printf 'c427823c\tdevice\nR5XYZ\tdevice\n' > "$FAKE_ADB_DIR/devices"; run
check "two phones: refuses" code 2
check "  and says why" said "More than one phone"
printf 'c427823c\tunauthorized\n' > "$FAKE_ADB_DIR/devices"; run
check "an unauthorised phone doesn't count" code 2
printf 'c427823c\tdevice\nemulator-5554\tdevice\n' > "$FAKE_ADB_DIR/devices"; run
check "one phone + an emulator, no export yet: says so" bash -c "[ \"\$(cat $FAKE_ADB_DIR/code)\" = 1 ] && grep -q 'No reports on the phone' $FAKE_ADB_DIR/last"
mk "$FAKE_ADB_DIR/download/reed-sync-reports-2026-12-06.zip"
touch "$FAKE_ADB_DIR/download/holiday.zip" "$FAKE_ADB_DIR/download/reed-sync-reports-x.zip" "$FAKE_ADB_DIR/download/notes.txt"
run
check "copies the export" test -f "$REED_REPORTS_DIR/reed-sync-reports-2026-12-06.zip"
check "  unzips it" test -f "$REED_REPORTS_DIR/reed-sync-reports-2026-12-06/report-3.json"
check "  only export files are pulled" bash -c "! grep -q 'pull.*\(holiday\|reports-x\|notes\)' $FAKE_ADB_DIR/calls"
check "  only from the phone" bash -c "! grep -q 'emulator-5554 \(shell ls\|pull\)' $FAKE_ADB_DIR/calls"
check "  never deletes or changes anything on the phone" bash -c "! grep -qE ' (rm|mv|push|install|uninstall|pm|am) ' $FAKE_ADB_DIR/calls"
check "summary: the book and chapter" said "A Test Book TEST W10 · audio chapter 6"
check "summary: what's wrong" said "AHEAD of the voice"
check "summary: what Reed tried and the status" said "Reed tried: listen,resync; 0 sentence starts moved; outcome nothing; status: STILL WRONG"
check "summary: the pairing with scores" said "heard: CLEAR, best section 7 (0.91)"
check "summary: the jump near the reported time" said "jump 1:23:20 → 1:24:00"
run
check "second run: not copied again" said "Already copied"
mk "$FAKE_ADB_DIR/download/reed-sync-reports-2026-12-07 (1).zip"; run
check "a renamed export (Downloads adds \" (1)\") is pulled too" test -f "$REED_REPORTS_DIR/reed-sync-reports-2026-12-07 (1).zip"
check "inside a night run without the fake adb: refused" bash -c "REED_FAKE_ADB= REED_NIGHT_CHILD=1 tools/fetch-reports.sh | grep -q Refused"
check "inside a day run without the fake adb: refused" bash -c "REED_FAKE_ADB= REED_DAY_CHILD=1 tools/fetch-reports.sh | grep -q Refused"
check "night and day runs may not call it" grep -qx 'Bash(tools/fetch-reports.sh\*)' tools/unattended-deny.txt
check "local/ is git-ignored" grep -qx '/local/' .gitignore

rm -rf "$FAKE_ADB_DIR"
echo "fetch-reports tests: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
