#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SWIFT_PKG="$ROOT_DIR/swift_core"
JNILIBS_DIR="$ROOT_DIR/Bcore/src/main/jniLibs"

echo "=== Running host Swift tests ==="
swift test --package-path "$SWIFT_PKG"

SDK_LIST="$(swift sdk list)"
echo "=== Installed Swift SDKs ==="
echo "$SDK_LIST"

ANDROID_SDK_ID="$(echo "$SDK_LIST" | grep -i android | head -n 1 | xargs || true)"
if [ -z "$ANDROID_SDK_ID" ]; then
  echo "ERROR: No Android Swift SDK installed." >&2
  exit 1
fi
echo "Using Android Swift SDK: $ANDROID_SDK_ID"

NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "$NDK_PATH" ] && [ -n "${ANDROID_HOME:-}" ]; then
  NDK_PATH="$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [ -z "$NDK_PATH" ] || [ ! -d "$NDK_PATH" ]; then
  echo "ERROR: Android NDK directory not found." >&2
  exit 1
fi
export ANDROID_NDK_HOME="$NDK_PATH"
echo "Using ANDROID_NDK_HOME=$ANDROID_NDK_HOME"

SETUP_SCRIPT="$(find "$HOME/.swiftpm" "$HOME/.config/swiftpm" -name "setup-android-sdk.sh" 2>/dev/null | head -n 1 || true)"
if [ -n "$SETUP_SCRIPT" ] && [ -f "$SETUP_SCRIPT" ]; then
  echo "Running $SETUP_SCRIPT ..."
  bash "$SETUP_SCRIPT" || true
fi

TOOLCHAIN_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
READELF="$TOOLCHAIN_BIN/llvm-readelf"
STRIP="$TOOLCHAIN_BIN/llvm-strip"
SDK_BASE_DIR="$(find "$HOME/.swiftpm" "$HOME/.config/swiftpm" -maxdepth 4 -type d -name "*android*.artifactbundle" 2>/dev/null | head -n 1 || true)"

copy_runtime_deps() {
  local so_path="$1"
  local out_dir="$2"
  local lib_arch_dir="$3"
  local ndk_lib_dir="$4"

  local needed
  needed="$("$READELF" -d "$so_path" | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p' || true)"
  for lib in $needed; do
    case "$lib" in
      libc.so|libm.so|libdl.so|liblog.so|libandroid.so|libz.so|libGLESv*.so|libEGL.so)
        continue
        ;;
    esac
    if [ -f "$out_dir/$lib" ]; then
      continue
    fi
    local found=""
    if [ -n "$SDK_BASE_DIR" ]; then
      found="$(find "$SDK_BASE_DIR" -path "*${lib_arch_dir}*" -name "$lib" 2>/dev/null | head -n 1 || true)"
      if [ -z "$found" ]; then
        found="$(find "$SDK_BASE_DIR" -name "$lib" 2>/dev/null | grep -E "${lib_arch_dir}|android" | head -n 1 || true)"
      fi
    fi
    if [ -z "$found" ] && [ -d "$ndk_lib_dir" ]; then
      found="$(find "$ndk_lib_dir" -name "$lib" 2>/dev/null | head -n 1 || true)"
    fi
    if [ -n "$found" ] && [ -f "$found" ]; then
      cp -f "$found" "$out_dir/$lib"
      "$STRIP" --strip-unneeded "$out_dir/$lib" 2>/dev/null || true
      echo "  Bundled dependency: $lib (from $found)"
      copy_runtime_deps "$out_dir/$lib" "$out_dir" "$lib_arch_dir" "$ndk_lib_dir"
    else
      echo "  WARNING: Runtime dependency not found locally: $lib"
    fi
  done
}

build_abi_candidates() {
  local abi="$1"
  local lib_arch="$2"
  local ndk_triple="$3"
  shift 3
  local candidates=("$@")

  local out_dir="$JNILIBS_DIR/$abi"
  mkdir -p "$out_dir"

  for triple in "${candidates[@]}"; do
    echo "=== Attempting Swift build for $abi ($triple) ==="
    if swift build --package-path "$SWIFT_PKG" -c release --swift-sdk "$ANDROID_SDK_ID" --triple "$triple" --static-swift-stdlib; then
      :
    elif swift build --package-path "$SWIFT_PKG" -c release --swift-sdk "$ANDROID_SDK_ID" --triple "$triple"; then
      :
    else
      continue
    fi

    local arch_prefix="${triple%%-*}"
    local built_so
    built_so="$(find "$SWIFT_PKG/.build" -path "*release*" -name "libSwiftEngineCore.so" | grep -E "$arch_prefix" | head -n 1 || true)"
    if [ -z "$built_so" ]; then
      built_so="$(find "$SWIFT_PKG/.build" -path "*release*" -name "libSwiftEngineCore.so" | head -n 1 || true)"
    fi
    if [ -n "$built_so" ] && [ -f "$built_so" ]; then
      cp -f "$built_so" "$out_dir/libSwiftEngineCore.so"
      copy_runtime_deps "$out_dir/libSwiftEngineCore.so" "$out_dir" "$lib_arch" "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$ndk_triple"
      "$STRIP" --strip-unneeded "$out_dir/libSwiftEngineCore.so" 2>/dev/null || true
      ls -lh "$out_dir"
      return 0
    fi
  done

  return 1
}

rm -rf "$JNILIBS_DIR"

if ! build_abi_candidates "arm64-v8a" "aarch64" "aarch64-linux-android" \
  "aarch64-unknown-linux-android28" \
  "aarch64-unknown-linux-android24" \
  "aarch64-unknown-linux-android31"; then
  echo "ERROR: Failed to compile SwiftEngineCore for arm64-v8a." >&2
  exit 1
fi

if ! build_abi_candidates "armeabi-v7a" "armv7" "arm-linux-androideabi" \
  "armv7-unknown-linux-androideabi28" \
  "armv7-unknown-linux-android28" \
  "armv7-unknown-linux-androideabi24" \
  "armv7-unknown-linux-android24"; then
  echo "INFO: 32-bit armv7 Swift build unavailable for this SDK; libswift.so fallback active on armeabi-v7a."
fi
