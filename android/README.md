# Acloud Android 0.2.1 alpha

A native Java dashboard and a foreground service for one Paper 1.21.4
build 232 process at a time. The first release targets 64-bit ARM devices
running Android 9 or newer. Allow at least 2 GiB free for installation,
the remapping cache and a small world. Larger worlds need additional space.

Version 0.2.1 fixes sign-out so the panel revokes the Android session.
To revoke older sessions, sign in to the web dashboard and sign out other devices under account security.

[See all five Android screenshots](screenshots/README.md)

## Dashboard

Use the top-left menu to open Console, Plugin or Cấu hình. Use the server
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
   app installed to preserve its local data. Install the [signed APK](dist/Acloud-0.2.1-arm64.apk?raw=true)
   ([SHA-256](dist/Acloud-0.2.1-arm64.apk.sha256)). Create a server via **Máy chủ** or use the default
   server. Manage heap, processor count, player cap and distance in **Cấu hình**.
2. For a public Java address, sign in to your existing panel.j2mc.online
   account before starting. Otherwise connect locally to 127.0.0.1:25565.
   Account sessions live in memory. Each profile is local to the app on
   this device. Changing the relay login does not isolate local files.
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
   can take several minutes. The public address appears once Paper reports
   ready and the relay accepts the signed session. Android and web profiles
   have distinct tunnel keys. Address collisions receive a numeric suffix.
6. Use **Dừng máy chủ** in the app or notification to save before exiting.
   Export a ZIP from **Cấu hình** while stopped. It includes world, server
   settings and plugin data. It excludes caches, logs, downloaded server
   binaries, the Java installation and relay identity. Backups can contain
   private player and plugin data. Uninstalling the app erases its private
   files. Restore ZIPs manually on a compatible host.

## Boundaries

The CPU setting is -XX:ActiveProcessorCount, a JVM concurrency hint. The RAM
value is -Xmx. Native allocations and the app consume additional memory.
The foreground service holds a partial wake lock while running. Android can
still suspend or terminate it. An external power supply does not prevent
thermal throttling. Test under supervision on each target device.

Paper binds to loopback in online mode. The authenticated relay passes
Minecraft Java streams over WSS with a pinned inner TLS 1.3 control session
and Ed25519 proof. The client strips the relay's PROXY v2 header. Plugins
will see loopback addresses, so avoid IP-based moderation or identification.
The current implementation covers Java TCP. Public Geyser UDP forwarding,
browser WASM plugins, world sync, automatic ZIP restore and multiple Java
versions are outside this alpha. The pinned Paper build is an older release.
Review its advisories before exposing a server to untrusted players.

## Rebuild on Linux x86-64

Use JDK 21+ with javac and keytool (tested JDK 25), Android SDK Platform 35,
Build Tools 35.0.0, NDK r27c, curl and zip. Set ANDROID_HOME and
ANDROID_NDK_HOME. For a custom SDK layout set BUILD_TOOLS and ANDROID_JAR.
Source files use Java 8 language features supported by D8. The build downloads the hash-checked Paper bundle from assets/runtime.lock
to compile the dashboard plugin against its API. Only the internal monitor
and its plugin.yml are packaged in dashboard.jar. The NDK builds
an ARM64 PIE launcher installed in the APK's native library directory.
It loads the verified Android Java runtime via JLI. No Termux app or root
access on the phone is required.

Run `./build.sh` from this directory. The output is `build/Acloud.apk`.
By default a local test keystore is generated. For release signing set
KEYSTORE to a single-key keystore path and supply KS_PASS in the environment.
Keep the signing key private and use the same key for future upgrades.
Dependency versions and hashes are in dependencies.lock. Runtime artifacts,
including Paper and the official Mojang server, are pinned separately in
assets/runtime.lock and are absent from the APK.

After a build, install the relay's locked Node dependencies with
`(cd ../tools/web-relay && npm ci --ignore-scripts)`. Run `./test.sh` using
Node 22.13+ with TCP port 25569 available. This tests jar handling, ZIP
export and a signed tunnel against a loopback relay. `./test.sh --runtime`
additionally exercises the runtime installer with real downloads. It does
not accept the EULA or start a game. Test the APK's lifecycle, notifications
and actual player connections on Android before considering a production rollout.
