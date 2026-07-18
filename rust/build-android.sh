#!/usr/bin/env bash
# Cross-compile the embedded Arti (Tor) client to Android jniLibs.
#
# Prereqs: rustup, cargo-ndk (`cargo install cargo-ndk`), an installed NDK, and
# the Rust Android target(s): `rustup target add aarch64-linux-android`.
#
# Usage:
#   ./build-android.sh                 # arm64-v8a only (fast; real devices)
#   ABIS="arm64-v8a armeabi-v7a x86_64 x86" ./build-android.sh   # release set
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
out="$here/../app/src/main/jniLibs"
: "${ANDROID_NDK_HOME:=$HOME/Android/Sdk/ndk/26.1.10909125}"
: "${ABIS:=arm64-v8a}"
: "${API:=26}"
export ANDROID_NDK_HOME

targets=()
for abi in $ABIS; do targets+=(-t "$abi"); done

cd "$here/arti-jni"
ANDROID_NDK_HOME="$ANDROID_NDK_HOME" cargo ndk "${targets[@]}" -p "$API" -o "$out" build --release
echo "Built $ABIS into $out"
