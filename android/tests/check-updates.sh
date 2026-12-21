#!/usr/bin/env bash
# Pass signed APKs in versionCode order, starting at 4 and ending at 7, 8 or 9.
set -euo pipefail
cd "$(dirname "$0")/.."
temp=$(mktemp -d "$PWD/build/update-check.XXXXXXXX")
trap 'find "$temp" -depth -delete' EXIT
[[ $# == 4 || $# == 5 || $# == 6 ]]
cert=180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080
code=4
for apk in "$@"; do
  apksigner verify --print-certs "$apk" > "$temp/signature"
  [[ $(awk '/certificate SHA-256 digest:/{print $NF}' "$temp/signature") == "$cert" ]]
  aapt2 dump badging "$apk" > "$temp/info"
  grep -qF "package: name='online.j2mc.acloud' versionCode='$code'" "$temp/info"
  if [[ $code == 9 ]]; then grep -qF "versionName='0.3.2'" "$temp/info"; fi
  zipalign -c -P 16 4 "$apk"
  for entry in assets/runtime.lock lib/arm64-v8a/libacloud.so lib/arm64-v8a/libcross.so; do
    unzip -p "$apk" "$entry" > "$temp/check"
    if [[ $code == 4 ]]; then cp "$temp/check" "$temp/${entry##*/}"; fi
    cmp "$temp/check" "$temp/${entry##*/}"
  done
  if [[ $code != 4 ]]; then
    unzip -p "$apk" classes.dex > "$temp/classes.dex"
    dexdump -d "$temp/classes.dex" | grep -a 'const-string' > "$temp/strings"
    stable='https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json'
    if [[ $code == 7 || $code == 9 ]]; then
      grep -qF "$stable" "$temp/strings"
      if grep -qF test-latest.json "$temp/strings"; then exit 1; fi
    else
      grep -qF test-latest.json "$temp/strings"
      if grep -qF "$stable" "$temp/strings"; then exit 1; fi
    fi
  fi
  head -1 "$temp/info"
  code=$((code+1))
done
