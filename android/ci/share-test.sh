#!/usr/bin/env bash
# Share an already signed test only after the owner requests a public test link.
# No signing key, build, stable feed or production relay access is needed.
set -euo pipefail
cd "$(dirname "$0")"
repo=kiemlol/Acloud
test "$GITHUB_REPOSITORY" = "$repo"
test "$GITHUB_REF" = refs/heads/ci/android
python3 - <<'PY'
import json,re
p=json.load(open('share-test.json'))
assert type(p['runId']) is int and p['runId']>0
assert type(p['versionCode']) is int and p['versionCode']>0
assert re.fullmatch(r'[a-f0-9]{40}',p['sourceCommit'])
assert re.fullmatch(r'[a-f0-9]{64}',p['sha256'])
assert re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+-test\.'+str(p['versionCode']),p['versionName'])
PY
run=$(jq -er .runId share-test.json)
source=$(jq -er .sourceCommit share-test.json)
code=$(jq -er .versionCode share-test.json)
version=$(jq -er .versionName share-test.json)
expected_sha=$(jq -er .sha256 share-test.json)
tag=android-v$version
apk=Acloud-$version-arm64.apk
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
curl --proto '=https' -fsSL --retry 3 https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json > "$work/stable-before.json"
gh api "repos/$repo/actions/runs/$run" > "$work/run.json"
jq -e --arg sha "$source" --arg repo "$repo" '
  .head_sha==$sha and .head_branch=="ci/android" and .event=="push" and
  .path==".github/workflows/android.yml" and .status=="completed" and
  .conclusion=="success" and .repository.full_name==$repo and .head_repository.full_name==$repo
' "$work/run.json" >/dev/null
# Confirm this came from the test build route rather than a preview or release.
gh api "repos/$repo/contents/android/ci/request.json?ref=$source" --jq .content |
  base64 -d > "$work/source-request.json"
jq -e --argjson code "$code" '.mode=="test" and .versionCode==$code' "$work/source-request.json" >/dev/null
attempt=$(jq -er .run_attempt "$work/run.json")
gh run download "$run" --repo "$repo" --name "signed-$version-$attempt" --dir "$work/input"
test -f "$work/input/$apk" && test ! -L "$work/input/$apk"
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"
printf '%s  %s\n' "$expected_sha" "$work/input/$apk" | sha256sum -c -
apksigner verify --print-certs "$work/input/$apk" > "$work/cert"
test "$(awk '/certificate SHA-256 digest:/{print $NF}' "$work/cert")" = 180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080
zipalign -c -P 16 4 "$work/input/$apk"
aapt2 dump badging "$work/input/$apk" > "$work/info"
grep -F "package: name='online.j2mc.acloud' versionCode='$code' versionName='$version'" "$work/info"
(cd "$work/input"; sha256sum "$apk" > "$apk.sha256")
gh api "repos/$repo/releases?per_page=100" > "$work/releases.json"
if ! jq -e --arg tag "$tag" 'any(.[]; .tag_name==$tag)' "$work/releases.json" >/dev/null; then
  gh release create "$tag" --repo "$repo" --target "$source" --draft --prerelease --latest=false \
    --title "Acloud Android $version (test)" \
    --notes "Signed Android test. Stop the server and back up before installing over the existing app. Physical device testing is still required."
  gh api "repos/$repo/releases?per_page=100" > "$work/releases.json"
fi
jq -e --arg tag "$tag" --arg sha "$source" '
  [.[]|select(.tag_name==$tag)] | length==1 and
  .[0].prerelease==true and .[0].target_commitish==$sha
' "$work/releases.json" >/dev/null
gh release upload "$tag" "$work/input/$apk" "$work/input/$apk.sha256" --repo "$repo" --clobber
gh release edit "$tag" --repo "$repo" --draft=false --prerelease --latest=false
url="https://github.com/$repo/releases/download/$tag/$apk"
curl --proto '=https' --proto-redir '=https' -fsSL --retry 4 --retry-all-errors "$url" > "$work/public.apk"
cmp "$work/input/$apk" "$work/public.apk"
curl --proto '=https' -fsSL --retry 3 https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json > "$work/stable-after.json"
cmp "$work/stable-before.json" "$work/stable-after.json"
printf '%s\n' "$url" >> "$GITHUB_STEP_SUMMARY"
