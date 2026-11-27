#!/bin/bash
# Sets up a Claude Code cloud session (Ubuntu 24.04, Java 21 and Gradle preinstalled, no emulator) to build Reed and run
# its computer tests (27 Nov 2026). Run it as the environment's setup script; it needs no password and asks nothing.
#
#   tools/cloud-setup.sh            Android SDK command-line tools + the platform, build tools, CMake and the pinned NDK
#   tools/cloud-setup.sh --no-ndk   everything except the NDK (~1.5 GB unpacked; only :archive's libarchive needs it)
#
# Installs into $ANDROID_HOME (default ~/android-sdk) and writes local.properties (sdk.dir). Running it again skips what
# is already there. Versions are read from the build files, so they never drift from what Reed uses:
#   compileSdk  (app/build.gradle.kts)       → platforms;android-<n>.0
#   ndkVersion  (archive/build.gradle.kts)   → ndk;<version>
#   cmake       (archive/build.gradle.kts)   → cmake;<version>
# Network (Custom network access): dl.google.com (SDK), plus the build's own downloads; see CLAUDE.md.
set -euo pipefail
cd "$(dirname "$0")/.."
started=$(date +%s)
NDK=yes
[ "${1:-}" = "--no-ndk" ] && NDK=no

ANDROID_HOME=${ANDROID_HOME:-$HOME/android-sdk}
export ANDROID_HOME ANDROID_SDK_ROOT=$ANDROID_HOME
CMDLINE_ZIP=commandlinetools-linux-16111833_latest.zip      # Android SDK command-line tools 20.x (Google's repository2-3.xml)
CMDLINE_SHA1=e025545c62a8e64c7559119566a569fb1dec5f60
BUILD_TOOLS=36.0.0                                          # what AGP 9.5 uses by default (the Mac has the same)

compile=$(grep -oE 'compileSdk = [0-9]+' app/build.gradle.kts | grep -oE '[0-9]+')
ndk=$(grep -oE 'ndkVersion = "[^"]+"' archive/build.gradle.kts | cut -d'"' -f2)
cmake=$(grep -oE 'version = "[0-9.]+"' archive/build.gradle.kts | head -1 | cut -d'"' -f2)
echo "Reed needs: platform android-$compile.0, build-tools $BUILD_TOOLS, cmake $cmake, NDK $ndk (install it: $NDK)"

SDKM=$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
if [ ! -x "$SDKM" ]; then
  echo "Downloading the SDK command-line tools…"
  tmp=$(mktemp -d)
  curl -fsSL --retry 3 -o "$tmp/tools.zip" "https://dl.google.com/android/repository/$CMDLINE_ZIP"
  echo "$CMDLINE_SHA1  $tmp/tools.zip" | sha1sum -c --quiet
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  unzip -q "$tmp/tools.zip" -d "$tmp"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf "$tmp"
fi

yes | "$SDKM" --licenses > /dev/null 2>&1 || true
pkgs=("platform-tools" "platforms;android-$compile.0" "build-tools;$BUILD_TOOLS" "cmake;$cmake")
[ "$NDK" = yes ] && pkgs+=("ndk;$ndk")
echo "Installing: ${pkgs[*]}"
yes | "$SDKM" --install "${pkgs[@]}" > /dev/null

# check what Reed's build will look for
test -d "$ANDROID_HOME/platforms/android-$compile.0"
test -d "$ANDROID_HOME/build-tools/$BUILD_TOOLS"
test -x "$ANDROID_HOME/cmake/$cmake/bin/cmake"
if [ "$NDK" = yes ]; then
  grep -q "^Pkg.Revision = $ndk$" "$ANDROID_HOME/ndk/$ndk/source.properties"
fi

echo "sdk.dir=$ANDROID_HOME" > local.properties
# 27 Nov 2026 ("Sessions: cloud, Mac and GitHub"): the copyright guard as a pre-commit hook, and CMUdict for the floors
tools/install-hooks.sh
[ -f tools/dictionary-src/cmudict.dict ] || python3 -I tools/build-dictionary.py --fetch-only > /dev/null || echo "CMUdict couldn't be fetched (raw.githubusercontent.com allowed?)"
echo "Done in $(( $(date +%s) - started )) s. ANDROID_HOME=$ANDROID_HOME (written to local.properties)."
echo "Next: tools/fetch-testpack.sh, export REED_REQUIRE_FLOORS=1, then the computer tests (docs/prompts/cloud.md)"
