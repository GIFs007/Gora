#!/usr/bin/env bash
# Build the Gora MASQUE Rust engine into libgora_masque.so per ABI.
#
# Usage:
#   bash scripts/build-masque-android.sh        # build all 3 ABIs
#   GORA_MASQUE_ABIS="arm64-v8a" bash scripts/build-masque-android.sh
#
# Output: app/src/main/jniLibs/<abi>/libgora_masque.so
#   (AGP packages src/main/jniLibs into the APK automatically.)
#
# Graceful skip (protects the working WireGuard-only release builds):
# if `cargo` or `cargo-ndk` is missing, or no Android NDK is found, this
# script prints a warning and exits 0 — the APK builds without MASQUE
# and MasqueEngine reports "not ready" at runtime (WireGuard fallback).
# Set GORA_MASQUE_STRICT=1 to make a missing toolchain a hard error
# (used by CI, so a broken MASQUE build fails the release instead of
# silently shipping without it).
#
# Requirements (when building for real):
# - Rust 1.97.1 (see rust-toolchain.toml) + the three Android targets
# - cargo-ndk (`cargo install cargo-ndk`)
# - Android NDK 29.0.14206865 (same version Usque pins). The 29 directory
#   under ANDROID_HOME/ndk/ or ANDROID_SDK_ROOT/ndk/ is preferred when it
#   exists, because the GitHub runner pre-sets ANDROID_NDK_HOME to the
#   bundled NDK 27 — using that first would silently build with NDK 27.
#   ANDROID_NDK_HOME / ANDROID_NDK_ROOT are used only as a fallback when
#   no 29 directory exists.
# - cmake 3.22.1 on PATH (quiche builds BoringSSL from source via CMake;
#   cargo-ndk finds the NDK's bundled CMake if ANDROID_NDK_HOME is set)
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CRATE="$ROOT/rust/masque-engine"
OUT="$ROOT/app/src/main/jniLibs"
NDK_VERSION="29.0.14206865"
STRICT="${GORA_MASQUE_STRICT:-0}"
ABIS="${GORA_MASQUE_ABIS:-arm64-v8a armeabi-v7a x86_64}"

warn_skip() {
  echo "WARNING: MASQUE engine not built: $1" >&2
  echo "WARNING: building APK without libgora_masque.so (WireGuard only, MASQUE will report not-ready)." >&2
  if [ "$STRICT" = "1" ]; then
    echo "ERROR: GORA_MASQUE_STRICT=1, failing the build." >&2
    exit 1
  fi
  exit 0
}

command -v cargo >/dev/null 2>&1 || warn_skip "'cargo' not found on PATH."
command -v cargo-ndk >/dev/null 2>&1 || warn_skip "'cargo-ndk' not found (install with: cargo install cargo-ndk)."
[ -f "$CRATE/Cargo.toml" ] || warn_skip "crate not found at $CRATE/Cargo.toml."

# Resolve the NDK: prefer the pinned NDK $NDK_VERSION directory under
# ANDROID_HOME/ndk/ or ANDROID_SDK_ROOT/ndk/ when it exists. Only then
# fall back to ANDROID_NDK_HOME / ANDROID_NDK_ROOT (on the GitHub runner
# ANDROID_NDK_HOME is pre-set to the bundled NDK 27.3.13750724, which
# must NOT win over an installed NDK 29).
NDK_HOME=""
for cand in "${ANDROID_HOME:-}/ndk/$NDK_VERSION" "${ANDROID_SDK_ROOT:-}/ndk/$NDK_VERSION" "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_ROOT:-}"; do
  if [ -n "$cand" ] && [ -d "$cand" ]; then NDK_HOME="$cand"; break; fi
done
if [ -z "$NDK_HOME" ]; then
  warn_skip "Android NDK $NDK_VERSION not found (install ndk;$NDK_VERSION or set ANDROID_NDK_HOME)."
fi
export ANDROID_NDK_HOME="$NDK_HOME"
export ANDROID_NDK_ROOT="$NDK_HOME"

# cargo-ndk maps ABI names to Rust targets.
declare -A TARGETS=(
  [arm64-v8a]="aarch64-linux-android"
  [armeabi-v7a]="armv7-linux-androideabi"
  [x86_64]="x86_64-linux-android"
)
NDK_TARGETS=""
for abi in $ABIS; do
  t="${TARGETS[$abi]:-}"
  if [ -z "$t" ]; then echo "ERROR: unknown ABI '$abi' (expected arm64-v8a, armeabi-v7a, x86_64)." >&2; exit 1; fi
  NDK_TARGETS="$NDK_TARGETS -t $t"
done

echo "Building MASQUE engine (libgora_masque.so) for ABIs: $ABIS"
echo "NDK: $NDK_HOME"
echo "Crate: $CRATE"
# --platform 24 matches the app's minSdk 24.
# cargo-ndk runs `cargo metadata` from the CURRENT directory to discover
# the package and does not forward --manifest-path to that step, so it
# must be run from inside the crate directory — running it from the repo
# root fails with "could not find `Cargo.toml`" (v1.0.7 run). The -o
# path is absolute, so the .so files still land in app/src/main/jniLibs.
# shellcheck disable=SC2086
(
  cd "$CRATE" || exit 1
  cargo ndk $NDK_TARGETS --platform 24 -o "$OUT" build --release
) || {
  echo "ERROR: cargo-ndk build failed — see the log above (likely quiche/boring API drift or the BoringSSL CMake build)." >&2
  exit 1
}

echo "MASQUE engine built:"
for abi in $ABIS; do
  ls -lh "$OUT/$abi/libgora_masque.so" || exit 1
done
