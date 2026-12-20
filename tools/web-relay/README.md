# Private relay for the browser server

For separate user accounts and one address per world, use the
[multi-user platform](PLATFORM.md). The instructions below cover single-owner mode.

Run one Java Edition server at a time on a fixed IPv4 address or DNS name.
The world and Rust server stay in your tab. A small Node.js service on a
public host passes Minecraft connections to the tab over secure WebSockets.
The browser only needs outbound HTTPS and WSS on port 443. This deployment
does not contact the Soulshale cluster, issue captcha tickets or register
custom names. The Minecraft server still uses online mode and Mojang's APIs.

## Setup

Use a dedicated host with Node.js 22.1 or newer, OpenSSL and Caddy 2.8 or
newer. Point the A records for `web.example.org` and `play.example.org` at
its public IPv4 address. Both names may be the same. Allow inbound TCP 80
and 443 for Caddy and 25565 for Minecraft. The player name must route
directly to the server, with no HTTP proxy. Allow outbound HTTPS.

1. Build the [browser page](../../docs/browser.md) or use a web bundle with
   these changes. Put the contents of the web directory in a dedicated
   static directory readable by Caddy, e.g. `/srv/soulshale-web`. Keep the
   relay, credentials and private key **outside** that directory.

2. From this directory, install and test the relay. Create the inner TLS
   certificate once. Keep both PEM files across restarts.

   ```sh
   npm ci
   npm test
   openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes \
     -subj /CN=private-relay -days 365 -keyout key.pem -out cert.pem
   export WEB_HOST=web.example.org
   export WEB_ROOT=/srv/soulshale-web
   export ORIGIN="https://$WEB_HOST"
   export PUBLIC_HOST=play.example.org
   npm start
   ```

3. Copy the 64 lowercase hex digits printed after `Relay fingerprint` into
   the head of the deployed `index.html`, replacing `FINGERPRINT` below.
   Update the tag when rotating the certificate. A custom page can instead
   call `rt.init({ relayFingerprint: 'FINGERPRINT' })` before starting.

   ```html
   <meta name="soulshale-relay" content="FINGERPRINT">
   ```

4. In another terminal in this directory, set the same `WEB_HOST` and
   `WEB_ROOT`, then start Caddy with the provided Caddyfile.

   ```sh
   export WEB_HOST=web.example.org WEB_ROOT=/srv/soulshale-web
   export PASSWORD_HASH="$(caddy hash-password)"
   caddy run --config Caddyfile
   ```

   **Keep authentication on the entire site, including /relay/**. Only
   the operator should have the password. The private gateway binds to
   loopback and trusts the local proxy to authenticate the operator.
   Never expose port 25581. The gateway checks the WebSocket Origin and
   verifies the tunnel key's signature. Any authenticated operator can
   claim the port while it is free. Use a trusted host, since it also
   proxies Mojang profile, public key and session lookups.

5. Visit `https://web.example.org`, sign in as `admin`, create a server and
   start it. Once the console shows Done and the relay is online, use
   **Copy address**. Share only `play.example.org:25565` with players.
   Keep the tab open. When changing origins, export your world on the
   old site first and import it on the new one.

## Checks

- If the relay fails to open, check the browser's Network tab for a WebSocket
  upgrade on `/relay/ws`, check the exact HTTPS origin (no trailing slash),
  and compare the configured fingerprint with the startup output.
- For an imported server, enable the tunnel and clear any old
  `tunnel.relay-pin`. The private relay has a single node.
- If players cannot join, test the advertised TCP port from another network
  and check that `/relay/fetch` can reach Mojang. Optionally set `PLAYER_PORT`
  to change both listener and advertisement. Changing `GATEWAY_PORT` also
  requires changing Caddy's upstream.
- The relay caps concurrent connections at 64 including status requests.
  A disconnect closes player streams. The tab automatically tries to
  reconnect and players can rejoin at the same address.
