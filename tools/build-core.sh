#!/usr/bin/env bash
# 构建 mihomo 内核 AAR（可选步骤）。
#
# 依赖：Go >= 1.21、gomobile、Android NDK r26+、ANDROID_HOME 已配置。
# 产出：app/libs/mihomo.aar
#
# 说明：mihomo 主仓不直接提供 gomobile 入口，社区通行做法是基于其 core 包
# 加一层 mobile 包装（可参考 ClashMetaForAndroid 的 libcore 模块）。
# 本脚本只负责「检查环境 + 调用 gomobile + 落位 + 提示下一步」。

set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CORE_REPO="${1:-}"

echo "== Lumen 内核构建 =="

command -v go >/dev/null 2>&1 || { echo "缺少 go，请安装 Go 1.21+"; exit 1; }
command -v gomobile >/dev/null 2>&1 || { echo "缺少 gomobile：go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init"; exit 1; }
[ -n "${ANDROID_HOME:-}" ] || { echo "缺少 ANDROID_HOME，请指向 Android SDK"; exit 1; }

if [ -z "$CORE_REPO" ]; then
  echo "用法：tools/build-core.sh /path/to/mihomo-mobile-wrapper"
  echo "  需要一个含 mobile 包的包装工程（对外暴露 start/stop/isRunning/version）。"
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

echo "已生成：app/libs/mihomo.aar"
echo "下一步："
echo "  1) app/build.gradle.kts 加 implementation(files(\"libs/mihomo.aar\"))"
echo "  2) 把 tools/GeneratedCoreBridge.kt.template 复制到"
echo "     app/src/main/java/com/lumen/network/core/engine/GeneratedCoreBridge.kt 并补全入口"
echo "  3) ./gradlew :app:assembleDebug"
