# Android fallback before 0.3.4

The owner requested a preserved 0.3.3 fallback before releasing 0.3.4. Keep the
original release and tag. No replacement APK is uploaded over these assets.

- Version 0.3.3, versionCode 13, package online.j2mc.acloud.
- Source tag android-v0.3.3 points to 4eaefc44db1beb3a63b7068aa2a76b88c3689422.
- APK https://github.com/kiemlol/Acloud/releases/download/android-v0.3.3/Acloud-0.3.3-arm64.apk
- APK SHA-256 a313bac0aad9b0dfacebaa832d8c6407796a444339cd6f801c42b71a4ffecc52.
- The saved manifest is previous-stable-0.3.3.json in this directory. It is a
  historical copy and is not the live update pointer.
- Publication of 0.3.4 also preserved the previous live manifest at
  https://github.com/kiemlol/Acloud/releases/download/android-stable/previous-13-51077618843.json.
- Original signer SHA-256 180e59e007d61881d6213526829d83f88ff59c751221f2aa8c872343c3755080.

A verified copy of the APK, checksum, source archive, release metadata and stable
manifest was also saved in the development workspace. The GitHub release and tag
provide the durable source of truth if that workspace is unavailable.

Android rejects code 13 over installed code 14. Restoring the old stable manifest
can stop further update offers but cannot downgrade devices that already
installed 0.3.4. Do not ask users to uninstall or clear app data to go back.

If rollback is needed, prepare a separate topic branch from the maintained
Android branch, restore the 0.3.3 application code, keep the package ID and
original signing certificate, and assign a fresh release name and code above
all distributed builds. With code 14 as the latest installed code, use at least
code 15. Inspect and test the preserved session/world/plugin data, then follow
the normal signing and publication approvals. Do not publish a rollback build
until the owner requests it.

Before installing an update, each device operator should export its own server
ZIP. The application/source fallback does not contain worlds from user phones.
The Paper 1.21.4 runtime pins and world layout remain unchanged in 0.3.4.


## Preserved 0.3.4 before the 0.3.5 file manager

- Original release/tag: android-v0.3.4, source commit
  8bdf727748fb4506b620d07d8335bdef6f44f641, versionCode 14.
- APK https://github.com/kiemlol/Acloud/releases/download/android-v0.3.4/Acloud-0.3.4-arm64.apk
- SHA-256 eb18b2e31317ecfd4573ca30fe5ca58280c3a6cb4e519735a811ee081346ca15.
- Historical manifest: previous-stable-0.3.4.json in this directory, also preserved at
  https://github.com/kiemlol/Acloud/releases/download/android-stable/previous-14-51094780649.json.
- A verified APK, stable manifest and exact-tag source archive are preserved in
  the workspace as well; the original GitHub release/tag remain the durable copy.

A future rollback after code 15 must restore the 0.3.4 application source under
code 16 or higher with the original package/certificate. Apply or discard pending
file operations and recover anything needed from trash in 0.3.5 first. The 0.3.4
implementation does not display the new private overlay/trash state. Back up
active server data externally before installation. Do not uninstall or replace
an existing release asset.

## Preserved 0.3.5 before local imports and full snapshots

- Original tag android-v0.3.5 at 84acc3103185f978960afcf3c8d318f8c990ccb6, code 15.
- APK https://github.com/kiemlol/Acloud/releases/download/android-v0.3.5/Acloud-0.3.5-arm64.apk
- SHA-256 abfe9e642820bdebd39872df7e8cff15a56df3c9b94d7b6d1d216a68d7f9e1aa.
- The exact stable offer is archived in previous-stable-0.3.5.json.

After distributing code 17, any rollback needs a fresh code of at least 18
with the same package ID and signing certificate. Before rolling back, apply
or discard pending local imports, stop Paper and export all needed snapshots.
The old app does not understand the new import operation or snapshot format.
Keep the existing installation and old release assets intact.
