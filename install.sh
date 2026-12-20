#!/usr/bin/env bash
# Bootstrap the reviewed release without requiring git or an existing checkout.
set -euo pipefail
umask 077
revision=13c5827b742d8d1de9a439f73c84ce289e77b0fb
if [[ ${1:-} != --check && $# != 2 ]]; then
  echo "Usage: bash install.sh example.org 203.0.113.10" >&2
  exit 1
fi
src=$(mktemp -d)
trap 'rm -rf -- "$src"' EXIT
echo "Downloading Acloud $revision..."
curl -fsSL --proto '=https' --retry 3 --connect-timeout 15 --max-time 300 \
  "https://codeload.github.com/kiemlol/Acloud/tar.gz/$revision" -o "$src/release.tar.gz"
tar -xzf "$src/release.tar.gz" -C "$src" --strip-components=1 \
  "Acloud-$revision/tools/web-relay" "Acloud-$revision/web" \
  "Acloud-$revision/LICENSE" "Acloud-$revision/NOTICE"
bash "$src/tools/web-relay/install-ubuntu.sh" "$@"
