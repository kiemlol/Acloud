# Acloud Android handoff

Start from `origin/ci/android` in kiemlol/Acloud. This is the maintained Android
branch, initially based on android-v0.3.2 (code 9). Work in a topic branch.
Keep source changes and tests in that branch until ready. To request a build,
fast-forward or merge into ci/android and change android/ci/request.json in
the push to ci/android. Commit the request with the code it describes.
There is no dependency on a workflow in main. A tag, PR or ordinary source
commit without a change to that file does not start this workflow.

    git fetch origin
    git switch -c android/my-change origin/ci/android
    # Edit and test. Set the mode, integer versionCode and notes in request.json.
    git add android/ci/request.json
    git commit -m "Request Android preview"
    git push origin HEAD:refs/heads/ci/android
    gh run list -R kiemlol/Acloud -b ci/android --limit 5

If the push is rejected because the remote advanced, fetch and reconcile
changes. Never force push over another developer. To repeat an existing
preview use Re-run jobs on the run page or update the request notes.

## Requests

* `preview` builds the test channel with a disposable key, runs tests and uploads
  a five-day artifact. Use a separate device or emulator. Never uninstall
  a production app to install this preview. No access to signing secrets.
* `test` builds a test-channel APK. The owner reviews the commit and approves
  the android-signing deployment before the original key is used. The signed
  APK is in the seven-day artifact. No GitHub Release or stable update.
  Treat artifacts in this public repository as public. Use a separate
  test-latest.json as described in ../updates/README.md.
* `release` needs a new numeric X.Y.Z and matching code in AndroidManifest.xml.
  The owner approves android-signing first. Inspect the signed APK, checksum
  and notes. Separately approve android-publish to publish the release and
  update android-stable/latest.json after public download verification.
  Press Reject to stop. Do not approve if the commit, workflow, build tools,
  secrets handling, or artifacts differ from the reviewed request.

Stable 0.3.5 uses code 15 and includes the live file manager/restart changes.
Keep the 0.3.4/code 14 release, source tag and historical manifest as fallback.
Use code 16 or higher for another submission after checking distributed builds.
Use a higher code than every build that users might already have installed.
An approved test can be upgraded with the next stable APK manually.
The test channel never sees stable offers. Keep the ID online.j2mc.acloud.
Use a single active submission. Pending runs check the branch tip before
signing and publication. Review deployments in GitHub Actions as kiemlol.
Never put credentials in the request, repository, logs or APK.

## Security and recovery

The two GitHub Environments must require the kiemlol reviewer and restrict
deployments to the exact ci/android branch. Self-review is necessary for
an individual owner pushing their own commits. Inspect every diff, especially
.github/workflows and android/ci. Do not approve a deployment from a fork.
Only android-signing holds ACLOUD_KEYSTORE_B64 and ACLOUD_KEYSTORE_PASSWORD.
Do not configure these as ordinary repository secrets. The signing runner
has no repository checkout or contents write permission. The publishing
runner uses the GitHub token and no Android signing key.

Verify the certificate with apksigner verify --print-certs. Its SHA-256 is
180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080.
Keep an offline encrypted copy of the keystore and password outside GitHub.
The alias is acloud. If access is lost, restore both environment secrets
from that backup. Never generate a replacement key for a production update.

Publication fails on duplicate tags. If it stops after publishing an APK,
check the exact release, tag, commit, signature and digest before recovery.
An APK alone does not change the stable feed. Previous manifests remain on
android-stable as previous-*.json. Restore a known-good one as latest.json
if a switch was interrupted, first checking that no newer offer was made.
Installed updates require a higher versionCode to roll forward.

## Sharing an approved test APK without a GitHub login

After the owner requests a durable public test link, change `share-test.json`
on a topic branch and push it into `ci/android`. This triggers
`android-test-share.yml`, which downloads an existing signed test artifact.
It verifies the source run, test request, package metadata, original signing
certificate and exact APK digest before uploading a separate prerelease.
The public asset is downloaded again and compared with the signed artifact.
This job has no signing keys and does not build an APK. It never selects a
latest release or updates the stable manifest. Leave `request.json` unchanged
when sharing an existing build so another build is not started.

A prerelease asset link has no Actions artifact expiry and supports anonymous
downloads while the repository, release and asset remain available. Public sharing does
not establish real-device compatibility. Report any device testing that remains
unverified when preparing an official release.

## Stable 0.3.3 publication recovery

The owner approved signing and publication in run 51057142005. The original APK
was published and verified, but GitHub returned cached 0.3.2 manifest content
after the asset rename. The job restored the previous offer and remains marked
failed in its history. The approved candidate was then independently checked
against the signed artifact and public APK, restored as latest.json and verified
through both a fresh query URL and the fixed public URL. The previous code 9
manifest remains archived. No APK rebuild or signing was needed for recovery.

The publisher now uses distinct public cache keys before and after renaming
latest.json, and checks the release asset ID and digest as well as downloaded
bytes. This avoids rolling back a correct pointer because of an old cached
redirect. APK verification still uses the exact immutable public download URL.
