# The server in a browser tab

`soulshale-web` runs the server in a browser tab: the same core, built for
`wasm32-wasip1-threads`, with a small JavaScript host (`crates/soulshale-web/web/`). Nothing is
installed; the world stays in the tab's private storage (OPFS) and can be exported as a ZIP.
Players join through the [tunnel](tunnel.md), since a page cannot listen on a port.
For a fixed address on your own host, see the [private web relay](../tools/web-relay/README.md).
The dashboard reports tunnel state, live metrics and player names per server.

## Running on a phone

The same browser runtime works on mobile when cross-origin isolation,
SharedArrayBuffer, WebAssembly threads, workers with synchronous OPFS handles,
Web Locks and compression streams are available. Serve the page over HTTPS
with both headers below. For a static deployment using the public relay, the
prebuilt web directory includes a _headers file for hosts supporting that format.
For multiple authenticated users build the site using [the platform helper](../tools/web-relay/PLATFORM.md).

| Browser RAM estimate | Phone budget | Automatic CPU thread cap |
| --- | ---: | ---: |
| Unknown or below 4 GiB | 512 MiB | 1 |
| 4 to below 8 GiB | 1024 MiB | 2 |
| 8 GiB and up | 1536 MiB | 3 |

Device Memory is approximate. The dashboard records a manual budget per
account and server on the device. It shows live allocated bytes separately
from the size of WebAssembly linear memory. The browser, worker stacks and
cached data use additional memory. New mobile worlds default to 4–6 chunks
of view distance, 3 of simulation distance and 6 player slots. Importing
an existing server keeps its own settings.

The dashboard requests a screen wake lock while a mobile session runs if
the setting is enabled and the browser allows it. The OS can still suspend
or terminate background tabs. Keep the phone plugged in as needed, monitor
temperature and download backups before changing browsers or accounts.
The game protocol remains Minecraft Java Edition.

## Building and trying it

```sh
export WASI_SDK_PATH=/path/to/wasi-sdk-34.0   # wasi-sdk 34 or newer
cargo xtask web                                # module and page in target/web/
cargo xtask web --serve 127.0.0.1:8080         # the same, then serves the page
cargo xtask web --smoke /tmp/web-server        # starts and stops the server under Node
cargo xtask web --smoke /tmp/web-server --runs 5   # five times, each with a fresh world
cargo xtask web-bundle /tmp/web-bundle         # the versioned web bundle of a release
cargo xtask web --smoke-browser                # first and second start in headless Chrome
cargo xtask web --e2e <soulshale-relay binary> # runtime end to end (local relay, a bot joins)
```

The web bundle (`soulshale-<version>-mc<minecraft>-web.tar.gz`, a release file; the nightly keeps
dev's as the artifact `web-bundle-dev`) holds the module, the runtime (`runtime.js`, `store.js`, `mirror.js`,
`files-worker.js`, `host.js`, `kernel.js`, `thread.js`, `wasi.js`, `zip.js`, `storage-opfs.js`), the dashboard (including `scene.js`), LICENSE, NOTICE and
THIRD-PARTY-LICENSES (needs cargo-about), and `manifest.json`: version, Minecraft version, commit,
the entry points (`entry`, `wasm`, `workers`, `storage`, `page`) and the size and SHA-256 of every
file. Its `hash` (the first 16 hex digits of the SHA-256 over the file sums) changes with any file;
all imports are relative, so a site serves the folder as it is under `/runtime/<hash>/` with
`Cache-Control: immutable`. The manifest also comes as `soulshale-<version>-mc<minecraft>-web.json`.

The page needs cross-origin isolation for its threads (`SharedArrayBuffer`): it must be served
with `Cross-Origin-Opener-Policy: same-origin` and `Cross-Origin-Embedder-Policy: require-corp`,
as `--serve` does. Any static host that sets these two headers works.

The page (`index.html`, `app.js`) is a developer page: several servers, start and stop, the
console, ZIP export and import, an own folder. At the first start the server downloads the
Vanilla data from Mojang like everywhere else; it is kept as one archive that the host serves as
the pack's folder (`soulshale_platform::fs::folder_archive`), so the native build's extra bundle
file (see [development](development.md)) is not made here.

## The runtime API

Pages use only `runtime.js` (no UI in it); the product page on the website does the same.

```js
import * as rt from './runtime.js';
rt.support()                      // { ok, missing, mobile, memory, folder, device }
rt.defaults({ memoryMiB, cores }) // { memoryMiB, pages, cores, maxCores, budgetMiB, viewDistance }
rt.servers.list() / get(id) / create({ name }) / remove(id) / rename(id, name)
rt.settings.get(id) / set(id, values)          // the web shell's settings mode, stopped only
rt.storage.estimate() / persist() / persisted() / serverBytes(id)
rt.zip.exportTo(id, writable, { what: 'world'|'server' }) / exportFile(id, { what }) / importFrom(id, file)
rt.folder.attach(id, dirHandle) / detach(id) / status(id) / permit(id) / sync(id) / resolve(id, keep, { backup })
const s = await rt.start(id, { eulaAccepted, memoryMiB, cores, onOutput, onEvent, onExit });
s.send(line); s.stop(); s.save(); s.kill();
```

`eulaAccepted: true` is the user's click on Start next to the Minecraft EULA sentence: the
runtime then writes `eula.txt` with `eula=true` (Vanilla's format, comment line and date) into
the server's folder if it does not accept the EULA yet. Without it, a server whose `eula.txt`
does not accept the EULA is refused (`eula`), as Vanilla refuses to start.

Errors are `RuntimeError`s with a `code` (`eula`, `busy`, `another-running`, `running`,
`folder-conflict`, `storage-full`, `no-world`, ...).

- **Storage:** OPFS `soulshale/servers/<id>.json` (metadata) and `soulshale/servers/<folder>/`
  (the server's files, the preopen `/` of its runs); `soulshale/cache/` (Vanilla data, shared,
  mounted at `/cache`) and `soulshale/tmp/` (mounted at `/tmp`). The kernel's path resolution
  refuses `..` above the preopen, so a run cannot name another server's files.
- **Locks:** Web Locks `soulshale:server:<id>` (one run, export or import of a server across
  tabs) and `soulshale:running` (one running server per browser).
- **Memory and cores:** the runtime accepts 512, 1024, 1536 and 2048 MiB.
  Desktop defaults to 1024 MiB, or 512 MiB on devices reporting less than
  4 GiB. Automatic mode targets half the reported logical cores, at least
  one and at most eight, with additional caps on compact devices and
  a ceiling of one thread per 128 MiB in automatic mode. Manual mode
  offers every integer from one through `navigator.hardwareConcurrency`
  on 8- and 12-thread devices at every RAM setting. This API reports
  logical processors available to the browser and may understate the
  hardware count. If unavailable the runtime uses one thread and the
  dashboard hides the CPU bar. On high-core-count machines, the selected
  heap and stack reservations must fit together within the 4 GiB wasm32
  address space. The dashboard explains this limit when applicable.
  The CPU bar shows the selected worker budget relative to the reported
  processors. Rust uses `SOULSHALE_CORES` to size its worker pools. The
  browser schedules actual CPU time and extra threads for I/O. The page
  cannot measure CPU utilization. The performance view also shows live
  tick duration against the 50 ms target for 20 TPS.
  The live heap budget reserves 32 MiB for fixed data. Stack reservations
  are additional to the selected budget.
- **Disk usage:** `rt.storage.serverBytes(id)` sums file lengths in the selected
  server folder, including its world and settings. During a run it reads file
  metadata through the kernel without forcing a world save. The result can
  change during a scan. The origin quota and free space shown alongside it
  are estimates shared across the site's servers, cache and other data.
  The storage bar compares estimated site usage to that shared quota.
  The separate server file size covers only the selected server.
- **ZIP:** streamed both ways (`zip.js`): data descriptors and ZIP64 (> 4 GiB), region files
  stored, the rest deflated. Export while running behind a save barrier (`save-off`,
  `save-all flush`, copy, `save-on`). Import finds the world by `level.dat` (≤ 2 folders deep:
  a whole server, a singleplayer save or a bare world), refuses `..`, absolute paths, drive
  letters, links and encrypted entries, checks the sizes against the free space, aborts an
  entry that inflates beyond its declared size, and writes into a new folder that replaces the
  old one only when complete.
- **Own folder (Chromium):** OPFS stays the live store; the folder is a mirror synced at save
  points (every 5 minutes, when the tab is hidden, at stop) with `.soulshale-sync.json` as its
  manifest. Changed in the folder only: copied in at the next start. Changed on both sides:
  `folder-conflict`; `folder.resolve` keeps the other side (`world-conflict-<time>/` in the
  folder, or a ZIP backup). A file the mirror never wrote is never removed.
- **Endpoints:** by default the runtime asks the public gateway for `/relays` and uses
  the first cluster node to answer `/ping` within three seconds. The tunnel and player
  streams use its gateway, falling back to the shared domain if opening it fails.
  `rt.start(id, { relay })` may select a cluster node explicitly
  (`<id>.relays.tunnel.soulshale.org`). A private deployment sets
  `rt.init({ relayFingerprint })` to use the site's own `/relay/ws` and `/relay/fetch`
  instead. Only localhost may use `rt.configure({ gateway, apiRelay, env })`.
- **Trust in the relay:** the server sends Mojang's session check (`hasJoined`) and its other
  Mojang API requests through the relay's `/fetch`, only to the operator's relays
  (`https://tunnel.soulshale.org:25581` by default, the same origin for private deployments,
  any on a developer page). The relay's
  answer decides who joins under which name: a dishonest or taken-over relay could let anyone
  join as any player, also as an operator, and place itself inside the encryption of the
  players' connections. Against an honest relay, play traffic stays encrypted between the
  player and the tab. A native server asks Mojang directly and does not need this trust.

## How it works

| Part | Where |
|---|---|
| The server | `soulshale-web` (`src/main.rs`): the server with a console on standard input and output. |
| Threads | One Web Worker per thread (`thread.js`), on one shared memory (`wasi-threads`). WASI tells no core count, so the host passes `navigator.hardwareConcurrency` (Node: `os.availableParallelism()`) as `SOULSHALE_CORES`, at most one core per 128 MiB of the memory's maximum; a value outside 1..=1024 is logged and counts as one core. |
| Memory | `soulshale-platform`'s WASI allocator (`alloc`): each thread keeps freed blocks of up to 4 KiB in its own lists, so the threads seldom wait on the C library's `malloc` and its one lock (with eight busy threads about three times the allocations per second). The caches stay small (128 KiB per thread, 1 MiB shared) and go back after bursts of work: WebAssembly memory never shrinks. Under `malloc`, the platform's `sbrk` (`wasi/brk.rs`) grows the memory 32 MiB ahead of what it hands out: other threads see a grow only a moment later (until then their bounds checks use the old size), so memory just grown must not reach them. |
| WASI preview 1 | The kernel worker (`kernel.js`): descriptors, files, clocks, randomness, `poll_oneoff`. The threads call it synchronously over shared memory. |
| Files | OPFS with synchronous access handles in the browser (`storage-opfs.js`), the machine's folder under Node (`storage-node.js`). |
| Network | `soulshale-platform`'s `browser` feature: streams to other hosts are WebSockets to the relay's gateway (`wss://<relay>:25581/`), HTTP goes through `fetch`. |
| Mojang's APIs | They answer browsers without CORS headers, so the session and services APIs go through the operator's relay gateway (`/fetch?url=`, see *Trust in the relay*); the Vanilla data comes from Mojang directly. |

### What the page gets from the shell

- **Status events.** The shell registers `ServerBuilder::events` and hands each event as one
  JSON object to the host import `soulshale_web.event`; the kernel passes it on in order with
  the output, and `startServer` calls `onEvent(object)`. Events (`event` field):
  `starting {step, percent}` (a step of the start finished), `ready`,
  `tunnel {state, address, message}` (`state`: `connecting`, `online`, `reconnecting`,
  `captcha`, `offline`), `captcha {url}`, `players {online, max, names}` (on changes, checked
  once a second), `saved {generation, flushed}` (every world saved; `flushed`: on disk, as
  after `save-all flush`), `storage-full {unwritten, message}` (writes fail, e.g. the
  browser storage quota is used up: the unsaved records stay in memory and are retried, a
  stop before they are written loses them), `storage-ok` (every kept record is written
  again), `stats {…}` (below), `stopping`, and `stopped {code}` (the shell ended, also after
  a failed start). Unknown fields and events are to be ignored: more come.
- **Console completion.** A line `\u0001complete <id> <text>` on standard input asks for the
  Tab completion of the console line `text` (the suggestions players get, from the console's
  level 4, an optional `/` first); the shell answers with the event
  `completion {id, start, matches}`, `start` the index in `text` (UTF-16 units) where the
  matches replace the rest. The runtime's `session.complete(text)` sends it and resolves to
  `{start, matches}`, or `null` without an answer within 2 s; `session.send` turns control
  characters into spaces. Console output keeps the `§` colour codes of the server's messages.
- **Stats.** Every 20 ticks (a second at the normal tick rate) while the server ticks, nothing
  while it is paused: `tps` (over those ticks, at most the tick rate), `mspt` and `msptMax`
  (mean and longest tick in ms), `ticks` (the ms of each of those ticks, oldest first, for a
  curve), `chunks` and `entities` (loaded in all worlds), `players`, `maxPlayers`,
  `memoryUsed` (bytes the server has allocated and not freed), `memoryReserved` (bytes of the
  wasm memory; it only grows, so it is the high-water mark and what reaches the limit; bundles
  without `memoryReserved` sent this size as `memoryUsed`) and `memoryLimit` (bytes, the runtime's `SOULSHALE_WEB_MEMORY_LIMIT`; `null` without it). The
  numbers are those the server measures anyway; without an event sink nothing is built.
- **Settings.** `startServer({args: ['settings', 'get']})` prints one JSON object on standard
  output and exits 0: `level-name`, `level-seed`, `gamemode`, `difficulty`, `view-distance`,
  `simulation-distance`, `max-players`, `white-list`, `enforce-whitelist`, `motd` (booleans and
  numbers typed), `profile`, `whitelist` (the names of `whitelist.json`) and `world-exists`.
  `['settings', 'set', '<json object>']` writes those keys (not `whitelist` and
  `world-exists`) into `server.properties` and `soulshale.toml` and exits 0, or writes nothing
  and exits 1 with the reason on standard error. A new `level-name` renames an existing world
  folder; `level-seed` cannot change once the world exists. No world is loaded.
- **Browser defaults** (`src/defaults.rs`, applied at the start and on every config reload):
  `online-mode` is always on (no one joins under another player's name, as far as the relay's
  session answer is honest, see *Trust in the relay*; the runtime sets
  `SOULSHALE_WEB_TEST=1` for local end-to-end tests with offline bots only), and where
  `soulshale.toml` does not set them: `storage.world-format = "anvil"` (an exported world opens
  in Vanilla), `tunnel.enabled = true`, `performance.threads.tick-phases` at most 4 and
  `storage.io-threads = 1` (every thread takes a 16 MiB stack of the tab's memory).

URL parameters of the developer page (localhost only): `gateway` (WebSocket address template, `{host}` and `{port}` are
replaced; default `wss://{host}:25581/`) and `api-relay` (prefix for Mojang API requests; empty
turns it off). Outside `localhost` only the operator's relays serve as `api-relay`.

A relay serves browser servers when its `listen.gateway` is set and its `[tls]` certificate is
publicly trusted (browsers refuse a self-signed one).

## What a tab cannot do

UDP (Bedrock players, voice chat, query), native plugins and the Paper plugin layer, restarts
that keep the players, and updates of the program. Turned on, they report at the start that the
target does not support them. A tab that is closed or put to sleep stops the server: export the world
to keep a copy outside the browser.
