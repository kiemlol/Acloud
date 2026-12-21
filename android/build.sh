#!/usr/bin/env bash
# No Gradle daemon required. See README.md for tool versions.
set -euo pipefail
cd "$(dirname "$0")"
out="$PWD/build"
bt="${BUILD_TOOLS:-${ANDROID_HOME:-}/build-tools/35.0.0}"
sdk="${ANDROID_JAR:-${ANDROID_HOME:-}/platforms/android-35/android.jar}"
cc="${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang"
mkdir -p "$out"/{deps,lib/arm64-v8a}
tmp=$(mktemp -d "$out/jobs.XXXXXXXX")
trap 'find "$tmp" -depth -delete' EXIT
mkdir -p "$tmp"/{classes,dex,assets}
# Stable is the only default. No environment variable or server response selects a channel.
test_build=false
unsigned=false
if [[ ${1:-} == --unsigned ]]; then
  unsigned=true
  shift
fi
case "$*" in
  "") cp AndroidManifest.xml "$tmp/AndroidManifest.xml" ;;
  "--test 5"|"--test 6")
    test_build=true
    sed -E 's/android:versionCode="[0-9]+" android:versionName="[^"]+"/android:versionCode="'$2'" android:versionName="0.3.1-test.'$2'"/' AndroidManifest.xml > "$tmp/AndroidManifest.xml" ;;
  "--test 8")
    test_build=true
    sed -E 's/android:versionCode="[0-9]+" android:versionName="[^"]+"/android:versionCode="8" android:versionName="0.3.2-test.8"/' AndroidManifest.xml > "$tmp/AndroidManifest.xml" ;;
  "--test "*)
    [[ $# == 2 && $2 =~ ^[1-9][0-9]{1,8}$ ]] || exit 2
    test_build=true
    sed -E 's/android:versionCode="[0-9]+" android:versionName="([0-9.]+)"/android:versionCode="'$2'" android:versionName="\1-test.'$2'"/' AndroidManifest.xml > "$tmp/AndroidManifest.xml" ;;
  *) echo "Usage: bash build.sh [--unsigned] [--test CODE]" >&2; exit 2 ;;
esac
echo "package online.j2mc.acloud; final class BuildChannel { static final boolean TEST = $test_build; }" > "$tmp/BuildChannel.java"
while read -r name uri hash; do
  file="$out/deps/$name.jar"
  [[ -f $file ]] || curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/$uri" -o "$file"
  echo "$hash  $file" | sha256sum -c -
done < dependencies.lock
bash native/build-cross.sh "$tmp/assets"
bash metrics/build.sh "$tmp"
cp assets/runtime.lock "$tmp/assets/"
cp ../LICENSE "$tmp/assets/LICENSE"
{
  echo "Acloud Android. Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft."
  echo "OkHttp 3.14.9 and Okio 1.17.5, Square. Apache 2.0 (see LICENSE)."
  echo "XZ for Java 1.10. 0BSD. https://tukaani.org/xz/java.html"
  echo "Bouncy Castle 1.83:"
  java -cp "$out/deps/bcprov-jdk15to18.jar" org.bouncycastle.LICENSE
} > "$tmp/assets/NOTICE"
"$cc" -O2 -fPIE -pie -Wl,-z,max-page-size=16384 -o "$out/lib/arm64-v8a/libacloud.so" native/launcher.c -ldl
"$bt/aapt2" compile --dir res -o "$tmp/res.zip"
"$bt/aapt2" link --manifest "$tmp/AndroidManifest.xml" -I "$sdk" --java "$tmp" -A "$tmp/assets" -o "$tmp/unsigned.apk" "$tmp/res.zip"
javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 -bootclasspath "$sdk:$bt/core-lambda-stubs.jar" -cp "$out/deps/*" -d "$tmp/classes" "$tmp"/online/j2mc/acloud/R.java "$tmp/BuildChannel.java" src/online/j2mc/acloud/*.java
(cd "$tmp/classes"; zip -q -r "$tmp/classes.jar" .)
"$bt/d8" --release --min-api 28 --lib "$sdk" --output "$tmp/dex" "$tmp/classes.jar" "$out"/deps/*.jar
(cd "$tmp/dex"; zip -q "$tmp/unsigned.apk" classes*.dex)
(cd "$out"; zip -q "$tmp/unsigned.apk" lib/arm64-v8a/libacloud.so lib/arm64-v8a/libcross.so)
"$bt/zipalign" -P 16 -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
if [[ $unsigned == true ]]; then
  cp "$tmp/aligned.apk" "$out/unsigned.apk"
  exit 0
fi
if [[ -z ${KEYSTORE:-} ]]; then
  KEYSTORE="$out/local.jks"
  export KS_PASS=android
  if [[ ! -f $KEYSTORE ]]; then
    keytool -genkeypair -alias local -dname 'CN=Acloud Local Test' -keyalg RSA -keysize 3072 -validity 7300 -keystore "$KEYSTORE" -storepass:env KS_PASS -keypass:env KS_PASS
  fi
fi
"$bt/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KS_PASS --out "$out/Acloud.apk" "$tmp/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs "$out/Acloud.apk"
sha256sum "$out/Acloud.apk"
