#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CORE_GO="$ROOT_DIR/core-go"
PATCHES="$ROOT_DIR/patches"
ABI="${ABI:-arm64-v8a}"
API_LEVEL="${API_LEVEL:-26}"
CLASH_META_REPO="${CLASH_META_REPO:-https://github.com/chen08209/Clash.Meta.git}"
CLASH_META_REF="${CLASH_META_REF:-8dcfec767d84431cd2dad88b99ef3b1cd450547e}"

if [ -z "${ANDROID_NDK_ROOT:-}" ]; then
  echo "ANDROID_NDK_ROOT is required" >&2
  exit 1
fi

case "$ABI" in
  arm64-v8a)
    GOARCH=arm64
    TRIPLE=aarch64-linux-android
    ;;
  armeabi-v7a)
    GOARCH=arm
    TRIPLE=armv7a-linux-androideabi
    ;;
  x86_64)
    GOARCH=amd64
    TRIPLE=x86_64-linux-android
    ;;
  *)
    echo "Unsupported ABI: $ABI" >&2
    exit 1
    ;;
esac

case "$(uname -s)" in
  Linux) HOST_TAG=linux-x86_64 ;;
  Darwin) HOST_TAG=darwin-x86_64 ;;
  *)
    echo "Unsupported host OS" >&2
    exit 1
    ;;
esac

TOOLCHAIN="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/$HOST_TAG/bin"
if [ ! -x "$TOOLCHAIN/${TRIPLE}${API_LEVEL}-clang" ]; then
  echo "NDK clang not found under $TOOLCHAIN" >&2
  exit 1
fi

if [ ! -d "$CORE_GO/Clash.Meta/.git" ]; then
  rm -rf "$CORE_GO/Clash.Meta"
  git clone --filter=blob:none "$CLASH_META_REPO" "$CORE_GO/Clash.Meta"
fi
git -C "$CORE_GO/Clash.Meta" fetch --tags origin
git -C "$CORE_GO/Clash.Meta" checkout --force "$CLASH_META_REF"
git -C "$CORE_GO/Clash.Meta" reset --hard "$CLASH_META_REF"
git -C "$CORE_GO/Clash.Meta" clean -fd

for patch in trojan-notls.patch trojan-xhttp.patch anytls-fix.patch; do
  git -C "$CORE_GO/Clash.Meta" apply -v "$PATCHES/$patch"
done

OUT_DIR="$ROOT_DIR/core/src/main/jniLibs/$ABI"
INC_DIR="$ROOT_DIR/core/src/main/cpp/includes/$ABI"
mkdir -p "$OUT_DIR" "$INC_DIR"

export GOOS=android
export GOARCH="$GOARCH"
export CGO_ENABLED=1
export CC="$TOOLCHAIN/${TRIPLE}${API_LEVEL}-clang"
export CXX="$TOOLCHAIN/${TRIPLE}${API_LEVEL}-clang++"
export CFLAGS="-O3 -Werror"

cd "$CORE_GO"
go build -ldflags="-w -s" -tags=with_gvisor -buildmode=c-shared -o "$OUT_DIR/libclash.so"
cp "$OUT_DIR/libclash.h" "$INC_DIR/libclash.h"
cp "$CORE_GO/bride.h" "$INC_DIR/bride.h"
ls -lh "$OUT_DIR/libclash.so" "$INC_DIR/libclash.h" "$INC_DIR/bride.h"
