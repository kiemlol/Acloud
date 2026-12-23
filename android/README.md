# Acloud Android

Version 0.3.6 (code 17) adds local imports and full ZIP snapshots. The 0.3.5 APK predates these changes.

> Stable 0.3.6 (code 17) is published with the original signing certificate. Keep the existing app installed when upgrading. The preserved 0.3.5/code 15 fallback and forward-version rollback procedure are documented in [rollback](updates/ROLLBACK.md). See [updates](updates/README.md).

A native Java dashboard and a foreground service for one Paper 1.21.4
build 232 process at a time. The first release targets 64-bit ARM devices
running Android 9 or newer. Allow at least 2 GiB free for installation,
the remapping cache and a small world. Larger worlds need additional space.

[See the Android screenshots](screenshots/README.md)

## Dashboard

Use the top-left menu to open the management pages listed below. Use the server
selector or the plus button to switch profiles or create a server while
stopped. The dashboard uses the same landscape (rendered from web/scene.js)
and vector paths (from web/app.js) as the browser dashboard.

The CPU card counts processors reported to Java against the available
device count. Shared storage refers to the app's filesystem, including
other data. AcloudDashboard is an internal Paper plugin supplied separately
from user plugins via --add-plugin. It samples the used Java heap, online
player count and one-minute TPS every 40 ticks on the server thread. The
service reads these samples from the local process pipe. No samples are
sent to the relay. Missing or stale readings show a dash while running.
The Console trash icon clears the in-memory display only.

## Run

1. Stop the server and export a backup before upgrading. Keep the existing
   app installed to preserve its local data. Install the [signed APK](https://github.com/kiemlol/Acloud/releases/download/android-v0.3.6/Acloud-0.3.6-arm64.apk)
   ([SHA-256](https://github.com/kiemlol/Acloud/releases/download/android-v0.3.6/Acloud-0.3.6-arm64.apk.sha256)). Create a server via **Máy chủ** or use the default
   server. Manage heap, processor count, player cap and distance in **Cấu hình**.
2. For a public Java address, sign in to your existing panel.j2mc.online
   account before starting. Otherwise connect locally to 127.0.0.1:25565.
   The session is encrypted with a device-local Android Keystore key in the
   no-backup directory. The app restores it after process death without saving
   the password. Remembered panel sessions last up to 30 days and can be revoked
   from the panel. Explicit logout deletes the local session before revocation.
   Each profile is local to the app on this device. Changing the relay login does not isolate local files.
3. Open **Plugin** to pick trusted Paper or Spigot .jar files for 1.21.4
   (up to 128 MiB per file). Their descriptors are checked before installation.
   This is not a security sandbox. Java plugins can access app data, other
   profiles and the network. Disable a jar or remove it while stopped.
4. Tap **Khởi động** and review the Minecraft EULA. The operator must
   explicitly accept before setup can proceed. The first setup downloads
   about 220 MB over HTTPS and verifies SHA-256 before extraction.
   Termux package availability can change. A missing or mismatched artifact
   aborts setup. Update the lock and re-test before shipping another build.
5. Keep the notification enabled. Inspect bootstrap progress and issue
   commands such as `list` or `tps` in **Console**. Initial Paper remapping
   can take several minutes. AcloudDashboard initializes Paper's block data
   cache when the plugin starts so the first fluid update can use it without
   building the cache under the tick watchdog. Paper prints `Done` before
   its first tick. The dashboard waits for the end of that tick before
   opening the relay. A public address requires an accepted relay session.
   Android and web profiles have distinct tunnel keys. Address collisions
   receive a numeric suffix.
6. Use **Dừng máy chủ** in the app or notification to save before exiting.
   Open **Sao lưu** while stopped, tap **Sao lưu**, then **Tải về** to save a
   complete ZIP outside app storage. The ZIP can contain private player data,
   plugin credentials and logs. Uninstalling the app erases its private files.
   See the snapshot and restore details below.

## Plugin store (preview)

Open **Plugin → Cửa hàng** and choose Modrinth or SpigotMC. Browse by
download count or enter a plugin name and tap **Tìm**. Use the globe to
review the publisher's project, compatibility and dependencies. **Cài plugin**
shows the selected server, source and build before downloading. The installed
tab keeps manual JAR installation, disable, enable and remove actions.
The store uses only public HTTPS endpoints. Its requests contain search terms,
pagination and catalog identifiers, never Acloud session credentials.

- Modrinth v2 filters by plugin loader and the pinned game version. Installation
  requires a matching stable release, a primary JAR and matching size and SHA-512.
- SpigotMC metadata is served by the unofficial Spiget API. A tested 1.21
  series label does not establish exact 1.21.4 support. Direct downloads use
  the latest hosted free JAR, without a publisher-provided digest. External
  downloads and premium listings link to the original project page.
- Both paths enforce a 128 MiB download limit, check the plugin descriptor,
  declared API version and main class against Java 21, and refuse duplicate
  plugin names including disabled and queued JARs. These checks cannot
  establish safety or runtime compatibility. Install dependencies separately.
  Plugins can access private app data and the network.
- The selected server receives the JAR via the Files journal. While Paper
  runs the active folder stays unchanged until the next start or restart.
  With Paper stopped the app applies it immediately. Nothing is uploaded to
  the panel or relay. No downloaded plugin code is included in the APK.

## Playing together on Java and Bedrock

1. Stop the server. Under **Cấu hình**, enable **Java + Bedrock** for this
   profile. Java-only remains the default. Disable any manually installed
   Geyser, Floodgate or ViaVersion jar first. The application checks for
   conflicts and keeps user files intact.
2. Sign in to Acloud for a public address and start the server. On the
   first cross-play launch the installer retrieves ViaVersion 5.13.2
   (about 6.4 MiB) from its GitHub release and checks SHA-256. The proxy
   runs on the phone and uses RAM outside the Paper heap. Leave headroom.
3. In **Tổng quan**, share the Java address with Java players. In Bedrock
   choose Add Server, copy the hostname from the Bedrock row and enter
   its port separately. Only share the assigned endpoint. A loopback
   address works on the hosting device alone. The Bedrock port is stable
   per relay identity and may differ from 19132.
4. The supported Bedrock releases are 1.26.40–44, 1.26.45, 1.26.50–52,
   1.26.60–66 and 1.26.70–71. Xbox authentication is required. Bedrock
   names begin with a dot. Both editions use the same Paper world, player
   cap and plugin data. Plugins that rely on Java-only UI or reject
   prefixed names may require additional configuration.

The existing relay must return `bedrock: true` on authenticated
`/relay/config`. Operators should check BEDROCK_IP and the firewall for
both UDP and TCP on the allocated range. See [relay setup](../tools/web-relay/PLATFORM.md).
No Java process on the VPS is needed. A separate authenticated WebSocket
attaches to the Java hostname and forwards RakNet, NetherNet HTTP signaling
and WebRTC datagrams. The assigned endpoint is advertised for both
signaling and legacy pings. Losing that socket does not restart Java.

With the switch on, Soulshale Proxy authenticates Java and Bedrock on
loopback ports 25565 and 19132 respectively. It translates to protocol 779.
ViaVersion adapts that protocol to Paper 1.21.4. The private Paper backend
listens on loopback 25566 with Velocity modern forwarding enabled and a
fresh shared secret per start. Direct backend logins are not supported.
Keep the backend private. The proxy installation and Bedrock identity live outside the server folder.
Treat the complete ZIP as private, including any credentials in Paper configuration. Turning
off the switch restores the Java-only launch path.

## Boundaries

The CPU setting is -XX:ActiveProcessorCount, a JVM concurrency hint. The RAM
value is -Xmx. Native allocations and the app consume additional memory.
The foreground service holds a partial wake lock and a best-effort Wi-Fi lock
while running. Under **Cấu hình → Cài đặt chạy nền**, allow unrestricted battery
use for Home, switching to Minecraft and screen-off operation. Android's system
prompt requires user approval. Some vendors also have their own background app
settings. The native launcher resets inherited timer slack before starting Java
so background timer coalescing is not passed into new JVM threads. The service
restores normal launching-thread priority before spawning native children.
Android can still suspend or terminate the processes, especially when a Minecraft
client competes for RAM. A killed server is not restarted automatically. An external power supply does not prevent
thermal throttling. Test under supervision on each target device.

In Java-only mode Paper binds to loopback in online mode. The authenticated relay passes
Minecraft Java streams over WSS with a pinned inner TLS 1.3 control session
and Ed25519 proof. The client strips the relay's PROXY v2 header. Plugins
will see loopback addresses, so avoid IP-based moderation or identification.
The Android edition uses the Rust cross-play frontend. Support for
browser WASM plugins, world sync, multiple Java
versions is outside this release. The pinned Paper build is an older release.
Review its advisories before exposing a server to untrusted players.

## Rebuild on Linux x86-64

Use JDK 21+ with javac and keytool (tested JDK 25), Android SDK Platform 35,
Build Tools 35.0.0, NDK r27c, curl and zip. Set ANDROID_HOME and
ANDROID_NDK_HOME. For a custom SDK layout set BUILD_TOOLS and ANDROID_JAR.
Source files use Java 8 language features supported by D8. The build downloads the hash-checked Paper bundle from assets/runtime.lock
to compile the dashboard plugin against its API. The compile-only classpath
is pinned in `metrics/compile.lock`. Only the internal monitor
and its plugin.yml are packaged in dashboard.jar. The NDK builds
an ARM64 PIE launcher installed in the APK's native library directory.
It loads the verified Android Java runtime via JLI. No Termux app or root
access on the phone is required.

Install the repository's Rust toolchain with the aarch64-linux-android
target, Python 3 and cargo-about (tested 0.9.3). Make sure cargo and
cargo-about are on PATH. The build compiles the native proxy, generates
its licence bundle and packages the 16 KiB aligned ARM64 executable.

Run `./build.sh` from this directory. The output is `build/Acloud.apk`.
By default a local test keystore is generated. For release signing set
KEYSTORE to a single-key keystore path and supply KS_PASS in the environment.
Keep the signing key private and use the same key for future upgrades.
Dependency versions and hashes are in dependencies.lock. Runtime artifacts,
including Paper and the official Mojang server, are pinned separately in
assets/runtime.lock and are absent from the APK.

After a build, install the relay's locked Node dependencies with
`(cd ../tools/web-relay && npm ci --ignore-scripts)`. Run `./test.sh` using
Node 22.13+ with TCP 25569 and TCP/UDP 19195 available. This tests jar handling, ZIP
export and both editions over a signed loopback relay. To probe a running ARM64
proxy listening on loopback port 19132 use `ACLOUD_NATIVE_TEST=1 ./test.sh`.
It checks two independent UDP peers, the advertised port, TCP signaling,
reconnection and the Java data path. `./test.sh --runtime`
additionally exercises the runtime installer with real downloads. It does
not accept the EULA or start a game. Test the APK's lifecycle, notifications
and actual player connections on Android before considering a production rollout.

For builds from another workspace, see [Android CI and approval](ci/README.md).

## Background and session regression checks

`bash test.sh` verifies remembered login, reopening encrypted session data,
network errors versus confirmed HTTP 401 expiry, and native timer slack before
JLI starts. Host JSON is a test-only dependency in tests/dependencies.lock.
The existing Java and Bedrock relay interoperability checks remain enabled.
These host checks do not exercise Android Keystore or vendor power management.

For stable 0.3.4, keep the current app installed and install the approved
APK over it. Sign in once to create the saved session. Allow background operation when
prompted, return and start the server. Compare foreground, Home, another app,
Minecraft and screen-off operation for at least ten minutes each. Record TPS,
relay connectivity and available RAM. A disconnect must keep the account and
retry. Stop the server, force-stop and reopen the app, and check the saved login.
Revoke this session from the panel and verify that only a confirmed expiry asks
for login again. Explicit logout must stay logged out after reopening. Check
world and plugin data after installing and after a clean stop. Device results
have not been verified in this environment.

## Management pages

The menu includes Overview, Console, Players, Performance, Configuration, Plugin,
Files, Backups, Account, Guide and application update settings. Page titles and
instructions are Vietnamese.

| Page | Android behavior |
| --- | --- |
| Players | Online names from the Paper monitor, kick, ban/pardon, OP/deOP and whitelist commands. Paper reports command outcomes in Console. |
| Performance | Up to 60 service-recorded TPS samples, touch inspection, average tick time, loaded chunks, entities, player count and JVM used/allocated heap. Stale data is shown as unavailable. |
| Files | Whole-server folders, compact clickable rows, breadcrumbs/search/order, a UTF-8 editor, create/local import/download/ZIP extraction/rename/multi-select moves/delete, durable live changes and recoverable previous/deleted entries. Symbolic links are not opened. |
| Backups | Three full ZIP snapshots per profile, download, full replacement and deletion. |
| Account | Panel user, authenticated relay limits, Bedrock availability, password changes with cookie rotation, other-device session revocation and explicit logout. |
| Guide | Linked instructions for hosting, editions, player permissions, performance, background operation, files/plugins, backups, account and APK upgrades. |

Account changes and full backups require a stopped server. Individual file editing, local copies, downloads, creation, renaming and deletion remain available while running. Player actions are available after the
first tick. No player names or performance history are sent to the relay. The
Android performance page measures JVM memory rather than WebAssembly memory.

## Full ZIP snapshots

Each **Sao lưu** writes a private ZIP of every regular file and directory under
the selected server, including empty folders, hidden files, Paper binaries,
caches, logs, world data, locks, plugins and configuration. Symbolic links are
never followed. Accounts, relay identity, CPU/RAM preferences, other profiles,
Java installation, pending edits, trash and the backup list live outside this
folder. Stop Paper first. A new archive needs additional space before the oldest
of three snapshots can be removed. The app flushes the ZIP, verifies its
digest and directory and atomically publishes it before pruning. Deleting a ZIP
or restoring one creates no additional backup.

**Khôi phục** requires a stopped server and explicit confirmation. Acloud
checks the archive hash, extracts to a separate directory with path, size,
CRC and free-space checks, checks stopped state again, then swaps the complete
folder using the restore journal. It holds world locks and never merges old
files into restored data. Allow space for the uncompressed snapshot alongside
the current server. Apply or discard outstanding edits before restoring.
**Tải về** copies a ZIP outside the app. Earlier partial backups remain
downloadable separately. Only complete snapshots in the local list are
restore targets. Legacy world-only operations, external folder sync and
automatic pre-restore backups have been retired.

## Live file management and restart

Files shows all data under the selected server profile, including plugin JARs,
plugin configuration/data, worlds, logs and Paper settings. Tap the whole row to
open a directory or supported text file; use the row menu for other operations.
The editor supports strict UTF-8 text up to 4 MiB, search, syntax colors,
line/column position, two-space insertion, reload, private drafts and dirty-close
confirmation. It refuses a stale save if another edit changed the file. Binary
world/JAR files are downloaded or replaced rather than edited as text.

While Paper runs, mutations go into a durable overlay outside the live server
folder. The browser and editor immediately show the pending version. Restart
first sends `save-all flush` and `stop`, verifies acknowledgements and a clean
process exit, closes the old relay/proxy, applies the queue and starts the same
profile. A failed save, timeout, explicit Stop or service destruction cancels
automatic restart. No failed server is restarted in a loop. Foreground service
ownership remains active through an approved restart and the relay identity and
saved account are retained. Android lifecycle/player testing was explicitly
omitted for this revision at the owner's request; only automated checks ran.

Stopped servers apply changes immediately, including before a backup. Application
is journaled per operation, atomic renames retain replaced/deleted files under
app-private trash, and an interrupted apply can resume. The Files menu exposes
trash restore/cleanup and discarding unapplied changes. Discarding a partially
applied queue keeps completed changes; previous data remains in trash. Trash and
pending payloads are outside the server ZIP and disappear on uninstall. Export
important backups outside the app.

Use **Tệp → +** to select multiple local documents or one directory tree.
The Android system picker grants access to the selection. Processing uses a
worker thread and no network upload. Choose keep-both, merge and skip, or
merge and replace. A new subtree occupies one journal operation. Local imports
allow up to 100,000 items per selection, 64 levels, 8 GiB of queued local
imports and sufficient device storage. The journal still allows 200 operations
including separate replacements when merging. New files and trees are renamed
into place on apply. When moving from the phone, the server must be stopped
and the provider must allow deletion. The destination and source are checked
against the bytes copied before any original file is deleted. Only empty source
folders can be removed. Session locks and generated plugin remapping caches
inside imported folders are skipped. Direct edits and ZIP extraction retain
their separate 512 MiB queue budget.

Plugin JARs imported directly under plugins
need a Bukkit/Paper descriptor. Runtime downloads, remapping cache, session locks
and the managed EULA file are read-only. Device/relay connection settings remain
app-managed. Editing server.properties synchronizes the supported player and view
limits with Configuration. Replaced/deleted copies remain in trash until manually
cleared; a large deleted world still occupies storage there.


ZIP files have an Extract action with a destination folder and optional explicit
overwrite. Expansion stages the entire batch before committing its journal; a
malformed archive, traversal, protected path, duplicate or exceeded limit leaves
the previous queue intact. The normal live/restart behavior applies. Direct Files
extraction supports 200 archive entries, 128 MiB per expanded file and 512 MiB
including other pending payloads. For larger archives, extract on the phone and
import the resulting directory. No ZIP entries become symbolic links.


Long-press or use Select multiple to check files and folders. The selection toolbar
supports batch delete and a destination-folder picker, including the root and
other nested directories. Batch moves are staged with one journal commit and
reject destination collisions or moving a folder into itself. Overlapping selected
parents/children are handled once. Restart is one tap without an extra confirmation;
normal data deletion/overwrite confirmations remain explicit.
