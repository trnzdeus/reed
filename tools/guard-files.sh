#!/bin/bash
# Copyright guard (27 Nov 2026): refuses anything that could be a book, audiobook or comic outside the few places made-up
# test files may live, anything under testdata/, and any file over 20 MB.
#   tools/guard-files.sh --staged    (the pre-commit hook: the files being committed)
#   tools/guard-files.sh --all       (CI: every tracked file)
# Allowed for book-like files: */src/test/resources/**, */src/androidTest/assets/** (tiny made-up test files with a README),
# testpack/** (the committed test-pack fallback: public-domain and our own material only, see CLAUDE.md "Sessions").
set -u
cd "$(dirname "$0")/.."
if [ "${1:-}" = "--staged" ]; then files=$(git diff --cached --name-only --diff-filter=AM); else files=$(git ls-files); fi
bad=0
while IFS= read -r f; do
  [ -z "$f" ] && continue
  case "$f" in
    testdata/*) echo "REFUSED (testdata/ is never committed): $f"; bad=1; continue;;
  esac
  lower=$(printf "%s" "$f" | tr '[:upper:]' '[:lower:]')
  case "$lower" in
    *.epub|*.m4b|*.m4a|*.mp3|*.aax|*.cbz|*.cbr|*.cb7|*.cbt|*.pdf)
      case "$f" in
        */src/test/resources/*|*/src/androidTest/assets/*|testpack/*) ;;
        *) echo "REFUSED (a book, audio or comic file outside the allowed test paths): $f"; bad=1;;
      esac;;
  esac
  if [ -f "$f" ]; then
    size=$(stat -f %z "$f" 2>/dev/null || stat -c %s "$f")
    [ "$size" -gt 20971520 ] && { echo "REFUSED (over 20 MB: $((size / 1048576)) MB): $f"; bad=1; }
  fi
  case "$f" in
    testpack/*)
      case "$f" in testpack/README.md|testpack/SHA256SUMS|testpack/testpack-version.txt|testpack/*-aligner.tar.gz|testpack/ocr-51.tar.gz) ;;
        *) echo "REFUSED (testpack/ holds only the test pack's own files): $f"; bad=1;; esac;;
  esac
done <<< "$files"
[ $bad = 0 ] && echo "Copyright guard: OK ($(printf "%s\n" "$files" | grep -c .) files checked)."
exit $bad
