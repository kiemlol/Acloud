# Acloud multi-user relay

Use this mode for a group of registered users. Each person signs into the HTTPS
site with their own credentials, starts a Java Edition server in their browser
and shares its address. Players use the unmodified Minecraft client. All Java worlds share one TCP listener. Bedrock uses a separate port per world.

## Deploy on a dedicated Linux VPS

Install Bash, Node.js 22.13+ with npm, OpenSSL and Caddy 2.8+. Use a dedicated
service user. Caddy needs permission to bind low ports. The helper starts a
Caddy instance of its own. If a proxy already owns ports 80/443, use the
existing proxy instructions below.

| DNS record | Type | Value |
| --- | --- | --- |
| panel.example.org | A | VPS IPv4 |
| *.play.example.org | A | VPS IPv4, DNS only |

Replace the example names throughout. Open inbound TCP 80, 443 and 25565.
Keep the gateway on loopback and the Caddy admin endpoint private. Do not
proxy the player names through an HTTP CDN or use a shared SRV target.
Allow outbound HTTPS for Mojang lookups.

From the repository root, run the following commands. Each account gets
a separate password. The helper prompts without echoing passwords and
stores only Caddy password hashes.

```sh
cd tools/web-relay
bash platform.sh setup
bash platform.sh add alice
bash platform.sh add bob
bash platform.sh run panel.example.org play.example.org
```

Setup installs the pinned dependencies, runs relay tests, builds the site
from the bundled web files and generates the inner TLS certificate on first
use. The run command stays in the foreground. Keep it running under a process
supervisor for persistent hosting. Only serve the generated `site/` directory.
Protect `accounts.caddy`, `key.pem` and `cert.pem` outside the document root.
Run setup again after updating the bundle.

## Accounts and sessions

Registration is public. The first boot imports existing Caddy password hashes
into SQLite, preserving usernames and browser storage paths. The first valid
login upgrades an imported password to scrypt. Keep accounts.caddy private.
It only seeds missing accounts on startup and never resets existing accounts.
Back up accounts.sqlite in the service state directory together with the
name registry. Use a SQLite online backup or stop the service before copying.
Losing the database loses newly registered users and may restore stale
bootstrap passwords.

On the login page choose **Đăng ký** or sign in with an existing account.
Remembered sessions last 30 days. Unchecked sessions use a browser session
cookie with a 24-hour server limit. Each account has at most 20 sessions.
Use **Tài khoản** to change the password, sign out, or revoke other sessions.
Password changes revoke other devices. Revocation disconnects their relay
streams. Worlds remain local to the device and browser profile.
On an Ubuntu systemd installation use `sudo acloud-passwd admin` from a
terminal to reset a forgotten password and revoke all sessions. Do not put
passwords in command arguments. Never reassign a username to another person.

## How to use it

Open https://panel.example.org in Chrome or Edge. Sign in and check the
account and DNS suffix at the top. Choose **Tạo máy chủ**, review the EULA
and choose **Khởi động** if you agree. Wait for Done and an online address,
then click **Sao chép**. Players enter the complete address in Minecraft
Java 26.4. Joining the bare IP cannot identify a world.

The account controls relay access. Worlds live in browser storage and stop
when the tab closes. The site separates account folders in the UI. Anyone
with access to the browser profile can access its local data, so use separate
profiles on shared computers. Back up the full server before switching sites,
profiles or devices. Keep `tunnel.key` private. Restoring that key with the
same account and domain preserves the address. Two copies of one key under
one account cannot claim the same address simultaneously.

## Player names

The dashboard requests a DNS label from the server display name when it
starts. For example, Smile becomes smile.play.example.org and Đảo Rồng
becomes dao-rong.play.example.org. Accents are folded away, separators
become hyphens, and a name with no usable characters becomes mc. Names
are limited to 32 characters and may be shorter for long domain suffixes.
The preview is a request. The online address is authoritative.

After authentication the relay assigns the first free name, appending
2, 3, etc. directly to resolve collisions. The same account and tunnel
key retain their reservation while offline, even after a relay restart.
Renaming takes effect at the next start and releases the previous short
name for reuse. The old s-<hash> route keeps working with the same
account, key and domain. Both routes share one server slot and player
limit. Copy the new address to friends after a rename.

Back up server-names.json in the systemd state directory
(/var/lib/acloud-relay by default) or the working directory for manual
runs. Keep the registry outside the public site. Each relay must have a
single writer. Deleting a local browser world does not contact the relay
to remove its reservation.

## Routing and limits

Caddy proxies the authentication and relay endpoints to the loopback gateway.
The gateway authenticates every relay request and socket using a secure cookie. The web page gets the account and
inner TLS fingerprint from the same origin over HTTPS. The relay verifies
the existing Ed25519 tunnel proof and derives a DNS label from the account
and public key. No per-server DNS writes or external registry are required.
The Minecraft handshake selects the active server. Each stream uses a
single-use token scoped to that account. Disconnecting one server releases
only its own players and route. Unknown addresses are closed.

Set these environment variables before the run command to override defaults.
Use the same gateway port for a reload. Restart the relay to change limits.

| Variable | Default | Meaning |
| --- | ---: | --- |
| MAX_SERVERS | 32 | Total active servers |
| SERVERS_PER_USER | 1 | Online servers per account across browser profiles |
| PLAYERS_PER_SERVER | 64 | Per-server TCP connections, including status queries |
| TOTAL_PLAYERS | 512 | Connections across all servers |
| PLAYER_PORT | 25565 | Public Minecraft TCP port |
| GATEWAY_PORT | 25581 | Loopback HTTP and WebSocket port |

The limits are admission caps. Measure bandwidth and load before increasing
them. One server can run per browser profile at a time. Public signups and sign-in attempts are throttled per IP. These limits
are not distributed protection against traffic floods.

## Existing Caddy service

Run setup and add users first. Set `ORIGIN=https://panel.example.org` and
`PLAYER_DOMAIN=play.example.org` when starting `node server.js` in the relay
directory. Leave `PUBLIC_HOST` unset. Use [Caddyfile.platform](Caddyfile.platform)
as a site configuration. Set
`WEB_HOST` to the web hostname and `WEB_ROOT` to the absolute generated site
directory in the Caddy service's environment. Give Caddy read access to the
site only. Keep the auth routes, trusted client IP replacement,
COOP/COEP headers and WebSocket support. Bind the gateway to loopback only
on a trusted machine. The relay host handles Mojang authentication queries.

## Verify

Test with two separate browser profiles and different credentials. Set a
different MOTD in each world and check each address in the Minecraft server
list. Stop one and verify the other still answers. Start the first again and
compare its address. If an address does not resolve, check the wildcard A
record. If the panel cannot connect, check `/relay/config`, the HTTPS origin,
the upgrade of `/relay/ws` and the configured limits.

## Fresh Ubuntu VPS

On a dedicated Ubuntu 24.04 x86_64 machine, configure the two DNS records
above and allow the public ports before installing. From the repository
root run these commands, replacing the domain and IPv4 address.

```sh
bash tools/web-relay/install-ubuntu.sh --check
sudo bash tools/web-relay/install-ubuntu.sh example.org 203.0.113.10
```

The first command tests a temporary build only. The installer downloads
pinned Node.js and Caddy archives and verifies their checksums. It asks
for the first account and password in the terminal. It reserves
`/opt/acloud-relay` and the `acloud-relay` system user, installs the
`acloud-relay.service` unit and starts the service. It leaves firewall,
SSH, and DNS settings to the operator. Use `journalctl -u acloud-relay`
for logs. New users can register directly from the login page.

## Updating the initial systemd deployment

For a machine provisioned with the original Ubuntu installer, stop the
worlds first. Run `bash update.sh YOUR_PUBLIC_IPV4` as root for the first
Bedrock upgrade. Use `bash update.sh` for subsequent upgrades.
This downloads the pinned release, checks the existing dependencies and
WebAssembly build, tests the relay and generates the site in a staging
directory. It backs up the affected files under /opt/acloud-relay, updates
the relay and dashboard, then restarts the service. Players will disconnect.
The script expects the original service name, ports and install paths.
It leaves accounts, certificates, domain settings and browser data in place.
Reload the page after the update and sign in again.

## Phase 2 plugins

Stop the server and back up the world before enabling plugins for the first
time. Accepting the upgrade switches that world to the 26.4.1 WASM build.
Removing the plugins keeps this build. Settings are per browser server.

Open Plugin, select an entry and press Cài đặt. The panel immediately saves
a registration module such as `plugins/AcloudShop.wasm` in that server's
browser storage. Mở thư mục plugins opens the actual directory before boot.
Shop installs Economy if missing. Remove Shop before removing Economy.
Uninstall removes the matching module but retains shared player data.
Previously selected built-ins migrate when selecting a stopped server.

Each small WASM file registers a feature and its commands at startup. The
implementation stays in the shared Rust build. The host checks the server's
private installation list and compares the bytes with the bundled package
before instantiating it. Imported files cannot activate themselves. Use
Cài lại for a missing file. A conflicting file is never overwritten or
deleted. Regenerate web/builtin-packages.js after changing registrations
with `node scripts/build-builtin-plugins.mjs` (Node 22+, WABT wat2wasm).

The five gameplay built-ins execute as part of the trusted Rust server. Third-party
WASM workers retain the separate v1 capability and resource limits.

* Essentials offers `/ac where`, `sethome`, `home`, `setspawn` and `spawn`.
  Locations work within the saved dimension. Spawn here is a warp point.
* Permissions offers `/ac role <online-name> guest|member|vip|manager` to
  console and level-4 operators. These roles affect Acloud commands only.
  Guests cannot use home, pay or buy. VIP prices are 90% rounded up per
  item. Managers can grant coins and set the shared warp.
* Economy starts each UUID at 100 coins. Use `/ac balance`, `/ac pay Alex 5`
  or, as a manager or owner, `/ac money Alex 5`. Targets must be online.
* Shop depends on Economy. Use `/ac shop` and `/ac buy bread 2`.
  The server debits before giving items and refunds rejected commands.
  A browser crash can interrupt this sequence. Balances, roles and locations
  share the world-local file `plugins/acloud-data.json` (2 MiB maximum).
* Auth relies on Java account authentication or the trusted Xbox gateway.
  Owners use `/ac auth add Alex`, `remove Alex`, `list`, `on` or `off`.
  Disabling the feature leaves the vanilla whitelist intact. No passwords
  are accepted through game chat.

## Browser crossplay

The two optional protocol modules are compiled into the Rust server WASM.
They use its memory and network workers, outside the untrusted plugin ABI.
Existing worlds with the former crossplay checkbox get both. Each can be
switched off separately. No Java runtime, proxy plugin or shared forwarding
credential is used for player authentication.

* AcloudVersions uses soulshale-multiversion on TCP 25565. The selected
  releases are listed in crates/soulshale-multiversion/src/lib.rs. This
  build covers Java protocols from 1.20 through 26.4.1. The previous
  Velocity port 25566 is retired.
* AcloudBedrock uses soulshale-bedrock for RakNet, NetherNet signaling,
  WebRTC, Xbox identity verification, encryption and translation. The
  supported Bedrock releases are 1.26.40–44, 1.26.45, 1.26.50–52,
  1.26.60–66 and 1.26.70–71. Use the Java hostname and the Bedrock port
  shown on the dashboard. The client needs an Xbox account. The display
  name prefix is a dot. UUIDs follow the Floodgate XUID convention.

For a fresh Ubuntu install the installer sets BEDROCK_IP to the supplied
public IPv4. When migrating the old shared gateway run
`sudo bash update.sh YOUR_PUBLIC_IPV4` with no active worlds. The update
backs up relay.env and disables the old acloud-crossplay systemd service
after checking the new relay. The old gateway files remain available for
rollback. Later updates keep the configured address. A manual deployment
can set BEDROCK_IP in the relay environment. Without it the Bedrock option
is unavailable. Allow HTTPS to the Minecraft authorization service to fetch
its OpenID configuration and token keys.

Allow TCP and UDP for BEDROCK_FIRST through BEDROCK_LAST (19132–19999 by
default) in the provider and OS firewall. The range must be reserved for
Acloud. Each world occupies one port number for both transports while
active. UDP probes have no hostname. The registry bedrock-ports.json in
the relay state directory keeps a stable reservation per account and
tunnel.key, including across renames and restarts. Back up that file. Do
not shrink the range across existing allocations. Expand it before the
868 default reservations run out.

The relay authenticates the WebSocket against the live tunnel owner. Its
binary stream uses a 9-byte header (big-endian u16 payload length, u8 kind,
IPv4, u16 port). Kind 0 advertises the public address, 1 carries one
datagram, 2, 3 and 4 open, transfer and close a short signaling connection.
Replies are limited to observed peers. The relay does not parse game data.
Disconnecting the control tunnel closes both listeners. Browser reconnects
restore the allocated port. Players may need to rejoin. Closing or suspending
the host tab still interrupts play.
