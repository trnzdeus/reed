#!/bin/bash
# Downloads the test pack (release testpack-v<N> on Reed's private repo: the four public-domain books' aligner folders and
# TEST 51) and unpacks it into testdata/, every file checked against SHA256SUMS. For cloud sessions and GitHub Actions.
#
#   tools/fetch-testpack.sh            download (if not already there in this version) and unpack
#   tools/fetch-testpack.sh --check    only say whether testdata/ has this pack version
#
# Ways in, in order: the gh CLI (logged in) → $GH_TOKEN → $GITHUB_TOKEN (Actions) → a committed copy in testpack/ (the
# fallback in CLAUDE.md "Sessions: cloud, Mac and GitHub"). Otherwise it says what's missing and exits 2.
set -uo pipefail
cd "$(dirname "$0")/.."
PACK=1
TAG=testpack-v$PACK
REPO=trnzdeus/reed
DEST=testdata
have=$(sed -n 's/^pack=//p' "$DEST/testpack-version.txt" 2>/dev/null)
if [ "$have" = "$PACK" ] && [ "${1:-}" != "--force" ]; then echo "Test pack v$PACK already in $DEST/."; exit 0; fi
[ "${1:-}" = "--check" ] && { echo "Test pack v$PACK is NOT in $DEST/ (found: ${have:-none})."; exit 1; }
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
got=""
for try in 1 2; do
  if command -v gh >/dev/null && timeout 600 gh release download "$TAG" -R "$REPO" -D "$tmp" --clobber >/dev/null 2>&1; then got="gh"; break; fi
  sleep 5
done
if [ -z "$got" ]; then
  token=${GH_TOKEN:-${GITHUB_TOKEN:-}}
  if [ -n "$token" ]; then
    api="https://api.github.com/repos/$REPO/releases/tags/$TAG"
    curl -fsSL -H "Authorization: Bearer $token" "$api" -o "$tmp/release.json" && \
    python3 -I -c 'import json,sys; [print(a["id"], a["name"]) for a in json.load(open(sys.argv[1]))["assets"]]' "$tmp/release.json" > "$tmp/assets" && \
    while read -r id name; do
      curl -fsSL -H "Authorization: Bearer $token" -H "Accept: application/octet-stream" \
        "https://api.github.com/repos/$REPO/releases/assets/$id" -o "$tmp/$name" || exit 3
    done < "$tmp/assets" && got="token"
    rm -f "$tmp/release.json" "$tmp/assets"
  fi
  if [ -z "$got" ] && [ -f testpack/SHA256SUMS ]; then cp testpack/* "$tmp/" && got="testpack/ (committed fallback)"; fi
fi
if [ -z "$got" ]; then
  echo "COULDN'T GET the test pack: no logged-in gh, no GH_TOKEN/GITHUB_TOKEN, no testpack/ folder." >&2
  echo "Fix: gh auth login (or export GH_TOKEN), or use the committed fallback (CLAUDE.md, 'Sessions')." >&2
  exit 2
fi
(cd "$tmp" && if command -v sha256sum >/dev/null; then sha256sum -c --quiet SHA256SUMS; else shasum -a 256 -c --quiet SHA256SUMS; fi) \
  || { echo "CHECKSUM MISMATCH in the test pack: nothing unpacked." >&2; exit 4; }
mkdir -p "$DEST"
for f in "$tmp"/*.tar.gz; do tar xzf "$f" -C "$DEST"; done
cp "$tmp/testpack-version.txt" "$DEST/testpack-version.txt"
echo "Test pack v$PACK unpacked into $DEST/ (via $got): $(ls "$tmp"/*.tar.gz | wc -l | tr -d ' ') parts, checksums OK."
