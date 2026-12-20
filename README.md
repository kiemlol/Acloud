# Acloud

[Hướng dẫn chạy trên Windows, macOS và Linux](HUONG-DAN.md) · [Private relay setup](tools/web-relay/README.md)

Acloud runs a Minecraft Java server in your browser using [Soulshale](https://github.com/hthoene/soulshale).
It includes a ready-to-run browser build, automatic public relay selection and a private relay for a fixed player address.

## Dashboard and phones

The Vietnamese dashboard includes server selection, start, stop, restart, a live
console, TPS history, online players, RAM usage, world settings and ZIP backups.
It creates an initial local server entry on the first visit. Starting the server
requires accepting the Minecraft EULA. Worlds stay in the original browser profile.

On a supported phone, visit the deployed HTTPS site in a full browser. The
WebAssembly server runs on that device. The mobile preset limits CPU threads,
view distance and simulation distance for small devices. Change RAM and CPU
thread budgets under **Cấu hình** while stopped. An 8- or 12-thread browser
can select any count up to 8 or 12 respectively. **Tổng quan** shows the
selected threads relative to the browser's reported total, live RAM usage,
the size of this server’s files and the site's shared storage usage. Keep the tab visible. Locking the screen or switching apps can
suspend the server even when Screen Wake Lock is available. See
[browser support and memory defaults](docs/browser.md#running-on-a-phone).

## Browser plugins

[Build and install Acloud WASM plugins](examples/acloud/README.md). The
dashboard keeps 26.4 until the owner explicitly selects 26.4.1 by installing
a plugin on that server. Back up the world first. The second module,
`web/acloud-web.wasm`, is built from this branch with the WASI SDK and
`cargo build --locked --profile web --target wasm32-wasip1-threads -p soulshale-web`.

## Host multiple users

[Deploy Acloud on a VPS](tools/web-relay/PLATFORM.md) to run many browser servers
behind one Minecraft port. Each invited user gets a separate login and each
server gets a stable address such as `s-58ae621c78f41b05186e.play.example.org`.
World storage and simulation remain in the browser. This mode requires wildcard
DNS and an HTTPS gateway.

## Quick start

1. Install [Node.js LTS](https://nodejs.org/). Download and extract the [ZIP](https://github.com/kiemlol/Acloud/archive/refs/heads/main.zip) or clone this repository.
2. Run **start.bat** on Windows or `node start.mjs` from the project folder on macOS or Linux.
3. Open [the local control page](http://127.0.0.1:3000/) in Chrome or Edge. Click **New server**, review the Minecraft EULA, accept it if you agree and click **Start**.
4. Wait for **Done** and an online relay. Use **Sao chép** to share the Minecraft Java 26.4 player address. Keep the tab open while playing and click **Dừng** before closing it.

The launcher serves the files in `web/` on loopback. It uses the public Soulshale relay by default.
For your own gateway, follow the [private relay instructions](tools/web-relay/README.md).
Browser storage is specific to the site and browser profile. Export the world before changing either.

## Source and versions

- The bundled WebAssembly module comes from [Soulshale 0.1.0-beta.34 for Minecraft 26.4](https://github.com/hthoene/soulshale/releases/tag/v0.1.0-beta.34%2Bmc26.4).
- The Rust source snapshot comes from [upstream dev at 162391fc4](https://github.com/hthoene/soulshale/commit/162391fc42bd11874e92b3df99e03dfc530652cf) for 26.4.1. Rebuilding it targets that newer version.
- Browser changes are in [crates/soulshale-web/web](crates/soulshale-web/web). The prebuilt page in [web](web) includes the same relay changes.
- See [upstream documentation](README-SOULSHALE.md), [browser build instructions](docs/browser.md), [LICENSE](LICENSE) and [NOTICE](NOTICE).
