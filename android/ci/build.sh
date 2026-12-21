#!/usr/bin/env bash
# Build in a job with no signing secrets and no write token.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
export PATH="$JAVA_HOME_21_X64/bin:$ANDROID_HOME/build-tools/35.0.0:$PATH"
export JAVA_HOME="$JAVA_HOME_21_X64"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install 'platforms;android-35' 'build-tools;35.0.0' 'ndk;27.2.12479018' >/dev/null
rustup target add aarch64-linux-android
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
curl -fsSL --retry 3 https://github.com/EmbarkStudios/cargo-about/releases/download/0.9.3/cargo-about-0.9.3-x86_64-unknown-linux-musl.tar.gz -o "$tmp/about.tar.gz"
echo "3ad1e94ea1e63d69d1961f4fb15ccbbe9575d906111f96d2cb4dce6df48f71b4  $tmp/about.tar.gz" | sha256sum -c -
tar -C "$tmp" -xzf "$tmp/about.tar.gz" --strip-components=1 cargo-about-0.9.3-x86_64-unknown-linux-musl/cargo-about
export PATH="$tmp:$PATH"
(cd ../tools/web-relay && npm ci --ignore-scripts)
args=()
if [[ $MODE != preview ]]; then args+=(--unsigned); fi
if [[ $MODE != release ]]; then args+=(--test "$CODE"); fi
bash build.sh "${args[@]}"
bash test.sh
if [[ $MODE == preview ]]; then
  mv build/Acloud.apk build/preview.apk
fi
