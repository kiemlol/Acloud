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
python3 tests/test_ci.py
if [[ $MODE == preview ]]; then
  mv build/Acloud.apk build/preview.apk
fi
apk=build/unsigned.apk
if [[ $MODE == preview ]]; then
  apk=build/preview.apk
  apksigner verify --print-certs "$apk" > "$tmp/preview-cert"
  if grep -Fq '180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080' "$tmp/preview-cert"; then
    exit 1
  fi
fi
zipalign -c -P 16 4 "$apk"
aapt2 dump badging "$apk" > "$tmp/info"
grep -F "package: name='online.j2mc.acloud' versionCode='$CODE' versionName='$VERSION'" "$tmp/info"
unzip -p "$apk" classes.dex > "$tmp/classes.dex"
dexdump -d "$tmp/classes.dex" | grep -a 'const-string' > "$tmp/strings"
stable='https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json'
test_feed='test-latest.json'
if [[ $MODE == release ]]; then
  grep -Fq "$stable" "$tmp/strings"
  if grep -Fq "$test_feed" "$tmp/strings"; then exit 1; fi
else
  grep -Fq "$test_feed" "$tmp/strings"
  if grep -Fq "$stable" "$tmp/strings"; then exit 1; fi
fi
sha256sum "$apk" >> "$GITHUB_STEP_SUMMARY"
