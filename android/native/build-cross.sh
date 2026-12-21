#!/usr/bin/env bash
# Invoked from android/build.sh with the release assets folder.
set -euo pipefail
ndk="${ANDROID_NDK_HOME:?}/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CC_aarch64_linux_android="$ndk/aarch64-linux-android28-clang"
export AR_aarch64_linux_android="$ndk/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
export CARGO_PROFILE_RELEASE_LTO=false CARGO_PROFILE_RELEASE_CODEGEN_UNITS=16
export CARGO_PROFILE_RELEASE_OPT_LEVEL=2 CARGO_PROFILE_RELEASE_STRIP=symbols
(
    cd ..
    cargo build --locked --release --target aarch64-linux-android -p soulshale-proxy
    python3 scripts/release/third-party-licenses.py --crate soulshale-proxy \
        --target aarch64-linux-android --output "$1/THIRD-PARTY-LICENSES"
    cp NOTICE "$1/SOULSHALE-NOTICE"
    cp "${CARGO_TARGET_DIR:-target}/aarch64-linux-android/release/soulshale-proxy" android/build/lib/arm64-v8a/libcross.so
)
