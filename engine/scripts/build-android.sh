#!/usr/bin/env bash
# Cross-compile the Android liblumenengine.so binaries into app/src/main/jniLibs.
# Requires Android NDK r27 (r21+ also works).
#   ANDROID_NDK_HOME=/path/to/ndk ./scripts/build-android.sh
set -euo pipefail

: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME first}"
BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
OUT="$(cd "$(dirname "$0")/../.." && pwd)/app/src/main/jniLibs"
API=21

export PATH="$BIN:$PATH"
export GOOS=android CGO_ENABLED=1

build() {
  local abi=$1 arch=$2 extra=$3 cc=$4
  echo "==> $abi"
  mkdir -p "$OUT/$abi"
  GOARCH="$arch" GOARM="$extra" CC="$cc" go build \
    -buildmode=c-shared -trimpath -ldflags "-s -w" \
    -o "$OUT/$abi/liblumenengine.so" .
}

build arm64-v8a   arm64 ""  aarch64-linux-android$API-clang
build armeabi-v7a arm  7   armv7a-linux-androideabi$API-clang
build x86_64      amd64 "" x86_64-linux-android$API-clang
build x86         386   ""   i686-linux-android$API-clang

echo "Done:"
ls -lh "$OUT"/*/liblumenengine.so
