# Android updates

The existing 0.3.0 alpha (code 4) has no updater. Back up the server, stop it and
install the current stable APK manually over the original. Keep the original installed.
Android will retain its private files when the package ID and certificate match.
The test APKs share the same private data. Android will reject a downgrade.

## Test channel

In the build environment described in the Android README, set KEYSTORE and KS_PASS
to the existing signing credentials without storing them in the repository.
Use the original certificate for upgrade testing.

```sh
bash build.sh --test 5
cp build/Acloud.apk build/Acloud-5.apk
bash build.sh --test 6
cp build/Acloud.apk build/Acloud-6.apk
python3 updates/test-manifest.py build/Acloud-6.apk https://qa.example.org/Acloud-6.apk > build/test-latest.json
```

Replace qa.example.org with an isolated HTTPS test host. The generator needs
apksigner and aapt2 on PATH. It only reads local files and writes JSON to stdout.
Serve the two files Acloud-6.apk and test-latest.json from the same origin. Use
a valid TLS certificate trusted by the device. The test app defaults to
https://localhost:9443/test-latest.json for an isolated device lab.
To use a different server, open **Cài đặt**, edit the test URL and save it.
The stable build has no test URL input. Test builds receive only test updates.
To leave this channel, install an approved stable APK with a higher code manually.

Open test 5 and verify the notice. **Để sau** dismisses this check. **Kiểm tra
cập nhật** in **Cài đặt** checks again. Choose **Cập nhật ngay**, grant Android's
per-source permission if needed and confirm the system installer. On a running
server the app first asks for consent, sends a synchronous Paper save and a stop,
and requires both log acknowledgements and a clean process exit. A timeout,
failure or state change cancels the update. If installation is canceled after
a stop, restart the server manually.

Before shipping, compare content hashes of a world, server.properties, installed
plugin files and profiles.xml before and after each install. Test cancel, denied
permission, network loss, same and lower codes, a damaged digest and a differently
signed package with a matching digest. Test real Paper saves on ARM64, including a
failed save. Test builds use no trust bypass and have no silent install path.

## Stable channel and approval

Stable 0.3.6 (code 17) was published after both owner approvals in
[run 51110898033](https://github.com/kiemlol/Acloud/actions/runs/51110898033).
The public APK matches the signed artifact and the original certificate. A local build alone does not publish it. The only discovery
URL is https://github.com/kiemlol/Acloud/releases/download/android-stable/latest.json.
It is independent of the branch, tags and GitHub's “latest release” selection.
Local builds publish nothing. The release workflow publishes only after separate
owner approvals for signing and publication. If the asset does not exist, the
automatic check fails silently. Manual checks report an error.

Keep the stable pointer unchanged until the owner approves publication. The
[example](stable.example.json) intentionally fails validation. After approval:

1. Verify the candidate package, version, signer and alignment. Run the offline
   checks from the Android directory with Android Build Tools on PATH.
   ```sh
   bash test.sh
   bash tests/check-updates.sh dist/Acloud-0.3.0-arm64.apk build/Acloud-5.apk build/Acloud-6.apk dist/Acloud-0.3.1-arm64.apk build/Acloud-8.apk build/Acloud.apk
   ```
   Here build/Acloud.apk must have been made by running bash build.sh without test arguments.
2. Publish the approved APK as Acloud-0.3.6-arm64.apk on the final android-v0.3.6
   GitHub Release. Keep prereleases and drafts out of the stable pointer.
3. Download the exact public asset link over HTTPS without authentication.
   Verify byte equality to the local APK, apksigner verification, the original
   signer, package, name and code. Abort on any failure.
4. Only then prepare latest.json with the verified SHA-256, actual release notes
   and draft set to false. Archive the old manifest and replace the asset on the
   fixed android-stable release as the last step. Download it again and check all fields.
   To stop further offers restore the previous manifest. A device that has already
   upgraded will require a fix with a higher versionCode.

The app requests no panel credentials for updates. Manifest downloads are capped
at 32 KiB and APK downloads at 128 MiB. HTTPS redirects cannot downgrade to HTTP.
The installer receives a read-only grant for one temporary APK in private cache.

## Paper startup diagnostic build

Use `bash build.sh --test 8` to build 0.3.2-test.8 over 0.3.1 (code 7).
It uses the isolated test feed. Back up the world before installing. Return to
the stable channel manually with a later signed stable build (code 9 or higher).
Do not uninstall or clear app storage.

The Android JVM disables spark's background profiler because its native Linux
library needs glibc. Manual profiling and Paper configuration files are unchanged.
Acloud waits for the first completed game tick before connecting the relay. If there is no tick 20 or 60 seconds after the
dashboard plugin starts, copy the latest `[Acloud]` stack sample from Console.

The installer honors GNU tar long file names. Older installations truncated
the OpenJDK security policy names, leaving Paper waiting for the initial
Mojang services key request after TLS initialization failed. On the next
launch the app restores all five names locally after verifying the pinned
OpenJDK file hashes. Update these hashes with the JDK pin. Run
`bash test.sh --runtime` to test extraction and migration.

## Moving from test.12 to stable 0.3.3

Stable 0.3.3 uses code 13, above test.12 code 12. Install the stable APK manually over test.12 with the original app still
installed. The package ID and original signing certificate stay the same.
The stable build uses the stable manifest and does not retain the test feed
selection. World, plugins, profiles and the device-local saved session keep
the same storage locations. Stop the server and export a backup first.
Actual Android installation and data retention still require device testing.

## Upgrading to 0.3.4

Install the original-key signed code 14 APK over stable code 13 or an older test.
Stop Paper first and export a server ZIP. World and plugin paths remain the same.
The saved session format continues to read the 0.3.3 payload and appends optional
relay-limit metadata that the 0.3.3 decoder can ignore. Backup ZIPs use standard
Java/Paper files. The 0.3.3 APK, source tag and stable manifest are preserved as
described in [rollback](ROLLBACK.md).

The release source is tag `android-v0.3.4`, commit
`8bdf727748fb4506b620d07d8335bdef6f44f641`. APK SHA-256 is
`eb18b2e31317ecfd4573ca30fe5ca58280c3a6cb4e519735a811ee081346ca15`.
The fixed public manifest was independently downloaded and verified as code 14.
The previous code 13 manifest is archived as `previous-13-51077618843.json`
on the android-stable release. No previous APK or source tag was replaced.


## Published 0.3.5 (code 15)

The owner requested official publication after automated checks, without another
emulator test. Both protected approvals completed in run 51094780649. The public
APK is byte-identical to the signed artifact, and the fixed stable feed returns
code 15. The 0.3.4 APK/source/tag and historical manifest remain preserved.
No package or signing identity changes.

The file overlay, private drafts and trash are new app-private state; Paper
worlds/plugins/settings keep their paths and formats. Stop/export a backup before
upgrading. Before any forward-version rollback to the 0.3.4 implementation,
apply or discard pending changes in 0.3.5 and restore anything needed from trash.
The old app does not present this new overlay/trash UI. A rollback APK must use
code 16 or higher once code 15 is distributed. Do not uninstall to downgrade.


Release source: android-v0.3.5 at 84acc3103185f978960afcf3c8d318f8c990ccb6.
APK SHA-256: abfe9e642820bdebd39872df7e8cff15a56df3c9b94d7b6d1d216a68d7f9e1aa.
The exact public asset was anonymously downloaded and independently checked for
original certificate, payload equality and matching stable manifest metadata.
The archived previous offer is previous-14-51094780649.json on android-stable.
Run 51093171505 was canceled before any artifact/signing so the final request
could include the bounded, consistent editor-snapshot revision fix.

## Published 0.3.6 (code 17)

The release tag android-v0.3.6 points to bb9af14cdf0eecc667c46c9ba482cbb2142cbdfb.
The original-key APK downloaded anonymously matches the signed artifact.
SHA-256 372b518951fbf64499d486a15ea08d6769e579fad34ca774ebd820cf8b1cd2d1.
The fixed stable URL returned code 17. The update parser shared by stable
0.3.2 through 0.3.5 accepted this manifest on the host. Physical upgrades,
Android document providers, device performance and real player behavior remain
unverified. No emulator was used for this release.

The preceding code 15 manifest on android-stable is archived as
previous-15-51110898033.json and matches previous-stable-0.3.5.json.
See [rollback](ROLLBACK.md) before downgrading features with a higher code.
