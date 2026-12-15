#!/usr/bin/env bash
set -euo pipefail
bin="${ANDROID_NDK_HOME:?Define ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CC_aarch64_linux_android="$bin/aarch64-linux-android26-clang"
export AR_aarch64_linux_android="$bin/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
cargo build --locked --release --manifest-path engine/Cargo.toml --target aarch64-linux-android
out=app/src/main/jniLibs/arm64-v8a
mkdir -p "$out"
cp engine/target/aarch64-linux-android/release/libnexa.so "$out/"
