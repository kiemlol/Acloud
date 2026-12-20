# Acloud browser plugins v1

In the dashboard, stop the selected server, make a ZIP backup, then open
**Plugin → Cài Welcome**. Review the permissions and the version change before
installing. The first installation on that server selects Minecraft 26.4.1.
It stays on 26.4.1 even after all plugins are removed. Other servers retain
their existing version. Start the server and enter `ac hello` in the console
or `/ac hello` in Java Edition. To greet new players, also grant **players**
and **broadcast**. To install an external plugin, select **Cài từ tệp**.
External files start with all optional permissions unchecked.

## Build a plugin

With Node 22.13+ and WABT installed, run these from the repository root.

```sh
wat2wasm examples/acloud/welcome.wat -o /tmp/welcome.raw.wasm
node examples/acloud/pack.mjs /tmp/welcome.raw.wasm examples/acloud/welcome.json /tmp/welcome.wasm
node --test web/test/*.mjs
```

Use the example as a template. The packer appends one custom section named
`acloud` containing UTF-8 JSON (max 4096 bytes). It checks the finished
binary with the same validator as the dashboard.

- Set `abi` to 1. Use an id matching `[a-z][a-z0-9_-]{1,31}`, a short
  display name and a version starting with a digit.
- Declare up to eight unique commands matching `[a-z][a-z0-9_]{0,23}`.
  Declare the commands permission exactly when this list is nonempty.
  Enabled plugins with that grant cannot share command names.
- Import one non-shared wasm32 memory from `acloud.memory` and export
  `on_event(i32 kind, i32 payloadByteLength) -> void`. No start section,
  WASI, extra memories or arbitrary host imports. The module runs in an
  isolated browser worker. Paper and Spigot JARs need a different runtime.

## Event payloads

| Kind | Event | Payload | Grant |
|---|---|---|---|
| 1 | ready | empty | always |
| 2 | command | arguments with normalized spaces | commands |
| 3, 4 | join, leave | player name from roster changes, sampled around once a second | players |
| 5 | stats | JSON with tps, online, max | stats |
| 6 | saved | empty | always |
| 7 | stopping | empty, best effort | always |

Every imported function in namespace `acloud` takes two i32s and returns an
i32. Pointers address UTF-8 bytes in the imported memory, without terminators.
`read(ptr,capacity)` copies the payload. `command` copies the current command
name and `actor` copies its sender (empty for console or missing players grant).
These functions return the number of bytes copied or -1 for insufficient
capacity. Declare players for actor and commands for command and reply.

`log(ptr,length)` writes to the dashboard console. `reply` sends literal
text to the command caller only. `broadcast` requires the broadcast grant.
Each returns 1 when accepted into the event batch or 0 when denied. Output
is prefixed with the plugin id. Guests have no raw console, filesystem or
network API. A trap discards the entire batch. Do not assume delivery during
shutdown. The queue holds 32 events. Player commands are limited to three per
player and ten total per plugin each second. Output is capped at four messages
per event, 512 bytes each and ten messages per second.

## Limits and persistence

A server can install eight files of up to 1 MiB each. The default is 8 MiB of
linear memory and 25 ms of elapsed callback time per second per plugin.
Maximum combined linear memory of enabled plugins is 128 MiB, in addition to
the server and the browser's worker and compiler overhead. Growth above the
limit fails. The worker stops for this session on a trap or excess time.
An unresponsive worker is terminated by a separate watchdog. Timers can be
delayed in background tabs. This is a soft time budget, not OS CPU metering.

Files are stored at `plugins/<id>.wasm` in this browser's server directory.
Grants, version selection, configuration and hashes are in per-server
metadata outside the ZIP. A copied file alone cannot activate itself.
When restoring a plugin world to a new server, install a plugin and approve
26.4.1 before starting the restored world. Only reviewed, hash-matching
files run. Reinstall to approve a replacement. A changed file is preserved
on removal. Download it using **Tệp** before reinstalling if needed.
