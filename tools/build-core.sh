#!/usr/bin/env bash
# Build the mihomo core AAR (optional, deprecated Android path).
#
# Requirements: Go >= 1.21, gomobile, Android NDK r26+, ANDROID_HOME configured.
# Output: app/libs/mihomo.aar
#
# Note: the mihomo repository does not ship a gomobile entry point. The common community approach
# is a thin mobile wrapper around its core package (see the libcore module of ClashMetaForAndroid).
# This script only checks the environment, invokes gomobile, places the artifact and prints the
# next steps.
#
# The Android app now ships the Go engine as liblumenengine.so; this script is kept for reference
# only. The Windows desktop build uses the prebuilt mihomo.exe under desktop/dist/cores.

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CORE_REPO="${1:-}"

echo "== Lumen core build =="

command -v go >/dev/null 2>&1 || { echo "go not found, please install Go 1.21+"; exit 1; }
command -v gomobile >/dev/null 2>&1 || { echo "gomobile not found: go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init"; exit 1; }
[ -n "${ANDROID_HOME:-}" ] || { echo "ANDROID_HOME is not set, point it to the Android SDK"; exit 1; }

if [ -z "$CORE_REPO" ]; then
  echo "Usage: tools/build-core.sh /path/to/mihomo-mobile-wrapper"
  echo "  Needs a wrapper project with a mobile package (start/stop/isRunning/version)."
  exit 1
fi

mkdir -p "$ROOT/app/libs"

(
  cd "$CORE_REPO"
  gomobile bind \
    -target=android/arm64,android/arm,android/amd64 \
    -androidapi 24 \
    -o "$ROOT/app/libs/mihomo.aar" \
    ./mobile
)

echo "Generated: app/libs/mihomo.aar"
echo "Next steps:"
echo "  1) add implementation(files(\"libs/mihomo.aar\")) to app/build.gradle.kts"
echo "  2) copy tools/GeneratedCoreBridge.kt.template to"
echo "     app/src/main/java/com/lumen/network/core/engine/GeneratedCoreBridge.kt and fill in the entry points"
echo "  3) ./gradlew :app:assembleDebug"