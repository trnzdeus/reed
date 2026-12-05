#!/bin/bash
# Makes a Reed release on THIS Mac (never in GitHub Actions: the signing key never leaves the Mac). 27 Nov 2026.
#
#   tools/release.sh                       build (or reuse) the version in app/build.gradle.kts and publish it
#   tools/release.sh --to-phone [SERIAL]   also copy the APK into the phone's Download folder and install it (only when
#                                          Terry types it; the serial defaults to the one real phone connected). If a
#                                          night/weekend run is going, it's paused at a safe point first and resumed after
#   tools/release.sh --test-pause          only that pause/resume handshake (no build, no phone)
#
# Steps (each one checks first and skips what's already done, so running it twice is safe):
#   1. The version: versionName / versionCode from app/build.gradle.kts. If the GitHub release vX.Y.Z already exists, its
#      APK is downloaded and reused (nothing is rebuilt or re-signed).
#   2. Otherwise: the working tree must be clean and on main; the versionCode must be higher than the last release's;
#      the plain-language notes docs/releases/vX.Y.Z.md must exist ("What's new": the steps merged since the last
#      release, a few lines each; `git log --first-parent --merges <last tag>..` lists them).
#   3. Builds the signed release APK (arm64): the keystore password comes from the macOS Keychain straight into Gradle's
#      environment, never into a file. Checks the signature is Reed's release key and the 16 KB alignment
#      (tools/check-16kb.py).
#   4. Tags vX.Y.Z, and creates a private GitHub pre-release with Reed-X.Y.Z.apk, its SHA-256 and the notes.
# Unattended runs (night.sh, day.sh) are refused this script (tools/unattended-deny.txt).
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
KS="$HOME/.reed-keys/reed-release.jks"
PHONE=""; TESTPAUSE=no
case "${1:-}" in
  --to-phone)  # the serial is optional: the one real phone that's connected (never an emulator)
    PHONE=${2:-$(adb devices | tr -d '\r' | awk 'NR > 1 && $2 == "device" && $1 !~ /^emulator-/ { print $1 }' | head -1)}
    [ -n "$PHONE" ] || { echo "No phone connected (adb devices): plug in the Redmi and allow USB debugging." >&2; exit 1; } ;;
  --test-pause) TESTPAUSE=yes ;;   # only the pause/resume handshake with a running night/weekend run: no build, no phone
esac

# A night or weekend run going? Ask it to pause at a safe point first (it parks its work on its branch and stops Gradle),
# so two Gradle builds never run in the project at once; resume it at the end, whatever happens (27 Nov / 5 Dec 2026).
NSTATE="${REED_NIGHT_STATE:-$HOME/Library/Logs/reed-night-state}"
run_alive() { [ -f "$NSTATE/pid" ] && kill -0 "$(cat "$NSTATE/pid")" 2>/dev/null; }
PAUSED_RUN=no; BACK_TO=""
resume_run() {
  [ -n "$BACK_TO" ] && [ "$(git branch --show-current)" != "$BACK_TO" ] && git checkout -q "$BACK_TO" 2>/dev/null
  if [ $PAUSED_RUN = yes ]; then echo "resume" > "$NSTATE/request"; echo "Asked the night/weekend run to resume."; fi
}
if run_alive; then
  echo "A night/weekend run is going: asking it to pause at a safe point (up to 20 minutes)…"
  echo "pause:tools/release.sh (a phone release)" > "$NSTATE/request"; PAUSED_RUN=yes
  trap resume_run EXIT
  for _ in $(seq 240); do [ -f "$NSTATE/paused" ] && break; sleep 5; done
  [ -f "$NSTATE/paused" ] || { echo "The run didn't reach a safe point in 20 minutes: nothing was built. Try again later." >&2; exit 1; }
  echo "The run is paused (since $(cat "$NSTATE/paused"))."
  if [ $TESTPAUSE = no ]; then
    pgrep -f GradleDaemon >/dev/null && ./gradlew --stop >/dev/null 2>&1
    BACK_TO=$(git branch --show-current)
    [ -z "$(git status --porcelain)" ] || { echo "The run left uncommitted changes on $BACK_TO: not building." >&2; exit 1; }
    git checkout -q main && git pull -q --ff-only origin main
  fi
fi
if [ $TESTPAUSE = yes ]; then
  [ $PAUSED_RUN = yes ] && { echo "Test: paused OK; resuming without building."; exit 0; }
  echo "Test: no night/weekend run is going."; exit 0
fi

NAME=$(sed -nE 's/^ *versionName = "([0-9]+\.[0-9]+\.[0-9]+)".*/\1/p' app/build.gradle.kts)
CODE=$(sed -nE 's/^ *versionCode = ([0-9]+).*/\1/p' app/build.gradle.kts)
[ -n "$NAME" ] && [ -n "$CODE" ] || { echo "Couldn't read versionName / versionCode from app/build.gradle.kts." >&2; exit 1; }
TAG="v$NAME"; APK_NAME="Reed-$NAME.apk"; OUT="build/release"; APK="$OUT/$APK_NAME"
mkdir -p "$OUT"
echo "Reed $NAME (versionCode $CODE)"

if gh release view "$TAG" >/dev/null 2>&1; then
  echo "The release $TAG already exists: reusing its APK."
  # its checksum first; a local copy with that checksum is the release's APK; only otherwise download it
  # (from GitHub's API, which lists each file's SHA-256: the company network may block GitHub's download server)
  want=$(gh release view "$TAG" --json assets -q ".assets[] | select(.name == \"$APK_NAME\") | .digest" | sed 's/^sha256://')
  [ -n "$want" ] || { echo "The release $TAG has no $APK_NAME." >&2; exit 1; }
  for f in "$APK" app/build/outputs/apk/release/app-release.apk; do
    if [ -f "$f" ] && [ "$(shasum -a 256 "$f" | cut -d' ' -f1)" = "$want" ]; then
      [ "$f" = "$APK" ] || cp "$f" "$APK"; break
    fi
  done
  if [ ! -f "$APK" ] || [ "$(shasum -a 256 "$APK" | cut -d' ' -f1)" != "$want" ]; then
    tmp=$(mktemp -d); gh release download "$TAG" --pattern "$APK_NAME" --dir "$tmp" && mv "$tmp/$APK_NAME" "$APK"; rm -rf "$tmp"
  fi
  echo "$want  $APK_NAME" > "$APK.sha256"
  (cd "$OUT" && shasum -a 256 -c "$APK_NAME.sha256")
else
  [ -z "$(git status --porcelain)" ] || { echo "The working tree isn't clean: commit first (a release must match a commit)." >&2; exit 1; }
  [ "$(git branch --show-current)" = main ] || { echo "Releases are made from main." >&2; exit 1; }
  last=$(git tag -l 'v*' --sort=-v:refname | head -1)
  if [ -n "$last" ]; then
    lastcode=$(gh release view "$last" --json body -q .body 2>/dev/null | sed -nE 's/.*versionCode ([0-9]+).*/\1/p' | head -1)
    [ -n "$lastcode" ] && [ "$CODE" -le "$lastcode" ] && { echo "versionCode $CODE isn't higher than $last's ($lastcode): raise it." >&2; exit 1; }
    echo "Last release: $last (versionCode ${lastcode:-?})."
  fi
  NOTES="docs/releases/$TAG.md"
  [ -f "$NOTES" ] || { echo "Write the release notes first: $NOTES. Steps merged since ${last:-the start}:" >&2
    git log --first-parent --merges --format='  %h %s' ${last:+$last..} | head -40 >&2; exit 1; }
  [ -f "$KS" ] || { echo "No release key at $KS (never make a new one if Reed is already on a phone: see docs/decisions.md)." >&2; exit 1; }
  REED_KEYSTORE_PASSWORD=$(security find-generic-password -s reed-release-keystore -a reed -w) \
    ./gradlew -q :app:assembleRelease
  ./gradlew --stop >/dev/null 2>&1 || true
  built=app/build/outputs/apk/release/app-release.apk
  [ -f "$built" ] || { echo "No signed APK was built (is the Keychain item reed-release-keystore there?)." >&2; exit 1; }
  # the signature must be Reed's release key
  signer=$(ls -d "$HOME"/Library/Android/sdk/build-tools/*/ | sort -V | tail -1)apksigner
  want=$(REED_KS_PW=$(security find-generic-password -s reed-release-keystore -a reed -w) \
    "$JAVA_HOME/bin/keytool" -list -keystore "$KS" -alias reed -storepass:env REED_KS_PW -v 2>/dev/null \
    | sed -nE 's/.*SHA256: *([0-9A-F:]+).*/\1/p' | tr -d ':' | tr 'A-F' 'a-f')
  got=$("$signer" verify --print-certs "$built" | sed -nE 's/.*certificate SHA-256 digest: ([0-9a-f]+).*/\1/p' | head -1)
  [ -n "$want" ] && [ "$want" = "$got" ] || { echo "The APK isn't signed with Reed's release key (got '$got')." >&2; exit 1; }
  echo "Signed with Reed's release key (certificate SHA-256 $got)."
  python3 -I tools/check-16kb.py "$built"
  cp "$built" "$APK"
  (cd "$OUT" && shasum -a 256 "$APK_NAME" > "$APK_NAME.sha256")
  # W9d: the release is shrunk by R8, so a crash report names renamed code; R8's mapping file turns it back into Reed's
  # real names (Android Studio's "Analyze Stack Trace" or retrace). Kept with each release (names only, no secrets).
  # (~70 MB as text, so gzipped)
  MAPPING="$OUT/Reed-$NAME-mapping.txt.gz"
  gzip -9 -c app/build/outputs/mapping/release/mapping.txt > "$MAPPING" || { echo "No R8 mapping file was made." >&2; exit 1; }
  body="$OUT/$TAG-notes.md"
  { cat "$NOTES"; echo; echo "---"; echo "File: $APK_NAME, versionCode $CODE, SHA-256 \`$(cut -d' ' -f1 "$APK.sha256")\`."
    echo "Signed with Reed's release key (certificate SHA-256 \`$got\`). Built on the Mac from $(git rev-parse --short HEAD)."; } > "$body"
  git rev-parse "$TAG" >/dev/null 2>&1 || git tag -a "$TAG" -m "Reed $NAME (versionCode $CODE)"
  git push -q origin "$TAG"
  gh release create "$TAG" "$APK" "$APK.sha256" "$MAPPING" --prerelease --title "Reed $NAME" --notes-file "$body"
fi
echo "APK: $APK ($(stat -f %z "$APK") bytes), SHA-256 $(cut -d' ' -f1 "$APK.sha256")"
echo "Release: $(gh release view "$TAG" --json url -q .url)"

if [ -n "$PHONE" ]; then
  if [[ "$PHONE" == emulator-* ]]; then echo "--to-phone is for a real phone, not $PHONE." >&2; exit 1; fi
  adb -s "$PHONE" get-state >/dev/null || { echo "The phone $PHONE isn't connected." >&2; exit 1; }
  dest="/sdcard/Download/$APK_NAME"
  size=$(stat -f %z "$APK")
  have=$(adb -s "$PHONE" shell stat -c %s "$dest" 2>/dev/null | tr -d '\r' || true)
  if [ "$have" = "$size" ]; then echo "Already on the phone: $dest ($size bytes)."
  else
    adb -s "$PHONE" push "$APK" "$dest" >/dev/null
    have=$(adb -s "$PHONE" shell stat -c %s "$dest" | tr -d '\r')
    [ "$have" = "$size" ] || { echo "Copy on the phone has $have bytes, expected $size." >&2; exit 1; }
    echo "Copied to the phone: $dest ($size bytes, the same as here)."
  fi
  # install over the old Reed (keeps the library: the same key); MIUI may refuse USB installs
  if adb -s "$PHONE" install -r "$APK" 2>&1 | tail -1 | tee /dev/stderr | grep -q Success; then
    echo "Installed on the phone: Reed $NAME."
  else
    echo "MIUI refused the USB install. On the phone: tap Install on the pop-up in time (Developer options → \"Install via USB\"), or open Files → Downloads → $APK_NAME and tap it." >&2
  fi
fi
