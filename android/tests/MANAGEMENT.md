# Android 0.3.4 management verification

The release adds native Players, Performance, Files, Backups, Account and Guide
pages. The relay protocol, Paper/runtime pins, package ID, signing certificate
and existing profile/world paths are unchanged.

## Automated checks

`bash android/test.sh` covers the following behaviors on the host:

- Profile-relative paths, symbolic links, malformed ZIPs, forbidden runtime
  entries, expanded-size limits and world-name validation.
- Full server and world-only ZIP round trips, retained plugin settings, empty
  directories, automatic before-restore ZIPs and active world session locks.
- Recovery after process death at each directory-rename boundary, including
  a concurrent recovery attempt. This does not simulate sudden storage failure.
- Extended Paper samples, bounded TPS history, player-name decoding and fixed
  moderation commands with invalid-name rejection.
- Password cookie rotation, other-session revocation, relay-limit retrieval and
  reading the saved 0.3.3 session payload. Account HTTP responses are mocked.
- Existing startup, save/stop, plugin, Java relay stream and Bedrock loopback
  UDP/TCP interoperability checks.

All application Java sources compile against Android API 35. The internal monitor
compiles against the pinned Paper 1.21.4 API. `python3 android/tests/test_ci.py`
checks release planning and publication guards. A local UI harness uses dummy
account/player/metric fixtures and a disposable signing key; it is excluded from
production sources and artifacts. It cannot start the ARM64 Paper launcher.

On the software Android 15 x86_64 emulator, the management file/ZIP/world-lock
and interrupted-restore suite passed. Android Keystore session save/reopen and
construction of all six native page views passed. Targeted touch smoke checks
covered page navigation, UTF-8 file preview, opening/canceling the password form,
the linked guide and local ZIP creation. Repeated System UI ANRs interrupted
earlier attempts. Full SAF picker export/import, persistent folder grants and
provider synchronization have not been verified. No end-to-end SAF result is claimed.

The official ARM64 build, host tests, signing and publication completed in
[run 51077618843](https://github.com/kiemlol/Acloud/actions/runs/51077618843).
The anonymously downloaded APK was byte-identical to the signed artifact, had
versionCode 14 and the official certificate, and the fixed stable manifest
returned the matching version and digest.

The repository-wide quick check is blocked by the missing Rust/Cargo toolchain
in this workspace and 136 existing provenance findings. No Rust crates, game
mechanics or relay production configuration were changed.

## Device acceptance

Use the original-key signed APK for upgrade checks. Before installation, stop
Paper and export a server ZIP outside app storage. Keep the original installed.

1. Upgrade from code 13 or an older test and compare profiles, world/plugin file
   hashes, saved login and CPU/RAM settings. Verify the stable update channel.
2. Start Paper, wait for its first tick, connect actual Java and Bedrock players,
   compare names and player count, exercise whitelist and OP only on test users,
   and inspect command outcomes in Console.
3. Compare tick time, TPS, chunks, entities and heap with Paper's own readings.
   Check stale states, graph inspection, Home, Minecraft and screen-off behavior.
4. Preview text and binary files, search/order/page folders, and export through
   the Android document picker while stopped. Attempt an export while running.
5. Create/export/import both ZIP types. Confirm automatic backups restore the
   prior state, full restore applies supported player/view limits, world-only
   restore retains plugins, and another profile remains unchanged.
6. Link a SAF subfolder, copy new ZIPs, repeat without duplicates, reopen the app
   and sync again. Test denied/revoked provider access and limited free space.
7. On a dedicated panel account, change a password, reopen the saved session,
   revoke another device and log out explicitly. Keep these mutations stopped.

Long-running ARM64 Paper, actual player moderation, vendor power management and
real-device upgrade/data retention have not been verified for this revision in
the development environment. A UI fixture or host loopback result is not evidence
of real-player compatibility or improved server performance.

The preserved 0.3.3 release and a forward-version rollback procedure are listed
in [ROLLBACK.md](../updates/ROLLBACK.md).
