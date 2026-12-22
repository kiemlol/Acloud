#!/usr/bin/env bash
# Runs on a fresh, separately reviewed runner. No signing secrets.
set -euo pipefail
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"
repo=kiemlol/Acloud
test "$GITHUB_REPOSITORY" = "$repo"
test "$GITHUB_REF" = refs/heads/ci/android
test "$(gh api "repos/$repo/git/ref/heads/ci/android" --jq .object.sha)" = "$GITHUB_SHA"
gh api "repos/$repo/actions/runs/$GITHUB_RUN_ID/approvals" |
  jq -e 'any(.[]; .state=="approved" and .user.login=="kiemlol" and any(.environments[]; .name=="android-publish"))'
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && $CODE =~ ^[1-9][0-9]{1,8}$ && $APK_SHA =~ ^[a-f0-9]{64}$ ]]
jq -e --argjson code "$CODE" '.mode=="release" and .versionCode==$code' android/ci/request.json
jq -er '.notes' android/ci/request.json > release-notes.md
cd signed
apk=Acloud-$VERSION-arm64.apk
tag=android-v$VERSION
base=https://github.com/$repo/releases/download
url=$base/$tag/$apk
cert=180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080
fetch() {
  curl --proto '=https' --proto-redir '=https' --max-time 120 --retry 4 --retry-all-errors \
    -H 'Cache-Control: no-cache' -fsSL "$1" -o "$2"
}
# Renaming a release asset can leave the old redirect cached at the fixed URL.
# Use distinct public query keys before and after publication, then verify bytes.
fetch_manifest() {
  fetch "$base/android-stable/latest.json?acloud-manifest=$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT-$1" "$2"
}
verify() {
  echo "$APK_SHA  $1" | sha256sum -c -
  apksigner verify --print-certs "$1" > cert.txt
  test "$(awk '/certificate SHA-256 digest:/{print $NF}' cert.txt)" = "$cert"
  zipalign -c -P 16 4 "$1"
  aapt2 dump badging "$1" > info.txt
  grep -F "package: name='online.j2mc.acloud' versionCode='$CODE' versionName='$VERSION'" info.txt
}
channel() { gh api "repos/$repo/releases/tags/android-stable"; }
rename_asset() {
  gh api -X PATCH "repos/$repo/releases/assets/$1" -f name="$2" --jq .name
}
verify "$apk"
sha256sum "$apk" > "$apk.sha256"
fetch_manifest before old.json
jq -e --argjson code "$CODE" '.channel=="stable" and (.versionCode|type)=="number" and .versionCode < $code' old.json
old_sha=sha256:$(sha256sum old.json | cut -d' ' -f1)
old_id=$(channel | jq -er --arg sha "$old_sha" '.assets[]|select(.name=="latest.json" and .digest==$sha)|.id')
# A duplicate release/tag is never overwritten.
if gh api "repos/$repo/git/ref/tags/$tag" >/dev/null 2>&1; then
  echo "The tag already exists. Inspect it before continuing." >&2
  exit 1
fi
gh release create "$tag" -R "$repo" --draft --target "$GITHUB_SHA" --title "Acloud Android $VERSION" \
  --notes-file ../release-notes.md "$apk" "$apk.sha256"
gh release edit "$tag" -R "$repo" --draft=false --latest
gh api "repos/$repo/releases/tags/$tag" | jq -e --arg commit "$GITHUB_SHA" \
  '.draft==false and .prerelease==false and .target_commitish==$commit'
fetch "$url" public.apk
cmp "$apk" public.apk
verify public.apk
# Generate the offer only after an anonymous fetch of the exact public URL.
candidate="candidate-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT.json"
jq --arg version "$VERSION" --arg url "$url" --arg sha "$APK_SHA" \
  '{channel:"stable",versionCode,versionName:$version,notes,apkUrl:$url,sha256:$sha,draft:false,prerelease:false}' \
  ../android/ci/request.json > "$candidate"
gh release upload android-stable -R "$repo" "$candidate"
new_sha=sha256:$(sha256sum "$candidate" | cut -d' ' -f1)
channel > channel.json
new_id=$(jq -er --arg n "$candidate" --arg sha "$new_sha" \
  '.assets[]|select(.name==$n and .state=="uploaded" and .digest==$sha)|.id' channel.json)
jq -e --argjson id "$old_id" 'any(.assets[]; .name=="latest.json" and .id==$id)' channel.json
archive="previous-$(jq -er .versionCode old.json)-$GITHUB_RUN_ID.json"
restore() {
  local current
  current=$(channel | jq -r '.assets[]|select(.name=="latest.json")|.id') || return 1
  if [[ "$current" == "$new_id" ]]; then
    rename_asset "$new_id" "$candidate" || return 1
  elif [[ -n $current ]]; then
    return 0
  fi
  rename_asset "$old_id" latest.json
}
trap 'restore' EXIT
rename_asset "$old_id" "$archive"
rename_asset "$new_id" latest.json
for attempt in 1 2 3 4 5; do
  if channel | jq -e --argjson id "$new_id" --arg sha "$new_sha" \
      'any(.assets[]; .name=="latest.json" and .id==$id and .digest==$sha)' >/dev/null &&
      fetch_manifest "after-$attempt" live.json && cmp "$candidate" live.json; then
    trap - EXIT
    printf 'Verified [%s](%s)\n' "$apk" "$url" >> "$GITHUB_STEP_SUMMARY"
    exit 0
  fi
  sleep 4
done
echo "Could not verify stable manifest. Restoring previous offer." >&2
false
