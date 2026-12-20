# Acloud

[Hướng dẫn chạy trên Windows, macOS và Linux](HUONG-DAN.md) · [Private relay setup](tools/web-relay/README.md)

Acloud runs a Minecraft Java server in your browser using [Soulshale](https://github.com/hthoene/soulshale).
It includes a ready-to-run browser build, automatic public relay selection and a private relay for a fixed player address.

## Quick start

1. Install [Node.js LTS](https://nodejs.org/). Download and extract the [ZIP](https://github.com/kiemlol/Acloud/archive/refs/heads/main.zip) or clone this repository.
2. Run **start.bat** on Windows or `node start.mjs` from the project folder on macOS or Linux.
3. Open [the local control page](http://127.0.0.1:3000/) in Chrome or Edge. Click **New**, review the Minecraft EULA, accept it if you agree and click **Start**.
4. Wait for **Done** and an online relay. Use **Copy address** to share the Minecraft Java 26.4 player address. Keep the tab open while playing and click **Stop** before closing it.

The launcher serves the files in `web/` on loopback. It uses the public Soulshale relay by default.
For your own gateway, follow the [private relay instructions](tools/web-relay/README.md).
Browser storage is specific to the site and browser profile. Export the world before changing either.

## Source and versions

- The bundled WebAssembly module comes from [Soulshale 0.1.0-beta.34 for Minecraft 26.4](https://github.com/hthoene/soulshale/releases/tag/v0.1.0-beta.34%2Bmc26.4).
- The Rust source snapshot comes from [upstream dev at 162391fc4](https://github.com/hthoene/soulshale/commit/162391fc42bd11874e92b3df99e03dfc530652cf) for 26.4.1. Rebuilding it targets that newer version.
- Browser changes are in [crates/soulshale-web/web](crates/soulshale-web/web). The prebuilt page in [web](web) includes the same relay changes.
- See [upstream documentation](README-SOULSHALE.md), [browser build instructions](docs/browser.md), [LICENSE](LICENSE) and [NOTICE](NOTICE).
