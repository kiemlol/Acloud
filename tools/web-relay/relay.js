// The gateway authenticates browser users. Players only see the Minecraft port.
// A relay without a domain preserves the original single-server operation.
import { createHmac, createHash, createPublicKey, randomBytes, verify, X509Certificate } from 'node:crypto';
import { createServer as httpServer } from 'node:http';
import { createServer as tcpServer } from 'node:net';
import { createServer as tlsServer } from 'node:tls';
import { WebSocketServer, createWebSocketStream } from 'ws';

import { reservations } from './names.js';
import { routeHandshake } from './routing.js';

const ALPN = 'soulshale-relay/1';

function field(text) {
  const bytes = Buffer.from(text);
  if (bytes.length > 255) throw new Error('Tunnel field too long');
  return Buffer.concat([Buffer.from([bytes.length]), bytes]);
}

function frame(type, ...parts) {
  const body = Buffer.concat([Buffer.from([type]), ...parts]);
  const size = Buffer.alloc(2);
  size.writeUInt16BE(body.length);
  return Buffer.concat([size, body]);
}

// Match soulshale-net/src/tunnel.rs. TCP/TLS records need not align with frames.
function control(socket, register) {
  if (socket.alpnProtocol !== ALPN) return socket.destroy();
  socket.setTimeout(10000, () => socket.destroy());
  socket.on('error', () => socket.destroy());
  socket.once('end', () => socket.destroy());
  const nonce = randomBytes(32);
  let key, requested;
  let online = false;
  let length = 0;
  socket.on('readable', function onFrame() {
    try {
      while (!socket.destroyed) {
        if (!length) {
          const header = socket.read(2);
          if (!header) return;
          length = header.readUInt16BE();
          if (!length || length > 1024) return socket.destroy();
        }
        const msg = socket.read(length);
        if (!msg) return;
        if (msg.length !== length) return socket.destroy();
        length = 0;
        if (!key) {
          if (msg.length < 37 || msg[0] !== 1 || ![1, 2].includes(msg.readUInt16BE(1))) return socket.destroy();
          // The length-prefixed requested name precedes the software field.
          const end = 36 + msg[35];
          if (end >= msg.length || end + 1 + msg[end] > msg.length) return socket.destroy();
          requested = msg.toString('latin1', 36, end);
          key = createPublicKey({
            format: 'der', type: 'spki',
            key: Buffer.concat([Buffer.from('302a300506032b6570032100', 'hex'), msg.subarray(3, 35)]),
          });
          socket.write(frame(0x81, nonce));
        } else if (!online) {
          const proof = Buffer.concat([
            Buffer.from('soulshale-relay auth v1\0'), nonce,
            socket.exportKeyingMaterial(32, 'EXPORTER-soulshale-relay-auth'),
          ]);
          if (msg[0] !== 2 || !verify(null, proof, key, msg.subarray(1))) return socket.destroy();
          if (!register(key, requested)) {
            socket.off('readable', onFrame);
            return;
          }
          online = true;
          socket.setTimeout(45000);
        } else if (msg[0] === 3 && msg.length === 9) {
          if (!socket.write(frame(0x86, msg.subarray(1)))) return socket.destroy();
        } else {
          return socket.destroy();
        }
      }
    } catch {
      socket.destroy();
    }
  });
}

// The player listener is IPv4. Never take the client's IP from a player packet.
function proxyHeader(player) {
  const header = Buffer.alloc(28);
  header.write('\r\n\r\n\0\r\nQUIT\n', 'ascii');
  header.set([0x21, 0x11, 0, 12], 12);
  header.set(player.remoteAddress.split('.').map(Number), 16);
  header.set(player.localAddress.split('.').map(Number), 20);
  header.writeUInt16BE(player.remotePort, 24);
  header.writeUInt16BE(player.localPort, 26);
  return header;
}

export function mojangTarget(value) {
  const url = URL.parse(value);
  if (!url || url.protocol !== 'https:' || url.port || url.username || url.password || url.hash) return null;
  if (url.hostname === 'sessionserver.mojang.com' &&
      /^\/session\/minecraft\/(hasJoined|profile\/[a-fA-F0-9]{32})$/.test(url.pathname)) return url;
  if (url.hostname === 'api.minecraftservices.com' &&
      /^\/(publickeys|minecraft\/profile\/lookup\/name\/[a-zA-Z0-9_]{1,16})$/.test(url.pathname)) return url;
  return null;
}

async function api(req, res) {
  const url = URL.parse(req.url, 'http://localhost');
  const target = req.method === 'GET' && url?.pathname === '/relay/fetch' && mojangTarget(url.searchParams.get('url'));
  if (!target) return res.writeHead(404).end();
  try {
    const response = await fetch(target, { redirect: 'error', signal: AbortSignal.timeout(10000) });
    const body = Buffer.from(await response.arrayBuffer());
    res.writeHead(response.status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }).end(body);
  } catch {
    res.writeHead(502).end();
  }
}

// A stable label requires both the same authenticated account and proof of
// possession of the same tunnel.key. Keep this route when names change.
function labelFor(user, key) {
  const digest = createHash('sha256').update(user).update('\0')
    .update(key.export({ type: 'spki', format: 'der' })).digest('hex');
  return 's-' + digest.slice(0, 20);
}

function bindStream(stream, account) {
  const timer = setTimeout(() => stream.destroy(), 10000).unref();
  stream.once('close', () => clearTimeout(timer));
  let first;
  function identify() {
    first ??= stream.read(1);
    if (!first) return;
    if (first[0] === 0x16) {
      stream.off('readable', identify);
      stream.unshift(first);
      clearTimeout(timer);
      account.tls.emit('connection', stream);
      return;
    }
    const rest = stream.read(23);
    if (!rest) return;
    stream.off('readable', identify);
    clearTimeout(timer);
    const greeting = Buffer.concat([first, rest]);
    if (!greeting.subarray(0, 8).equals(Buffer.from('SSRSTRM1'))) return stream.destroy();
    const id = greeting.subarray(8).toString('hex');
    const player = account.pending.get(id);
    if (!player || player.destroyed) return stream.destroy();
    account.pending.delete(id);
    player.setTimeout(0);
    player.once('close', () => stream.destroy());
    stream.once('close', () => player.destroy());
    stream.write(proxyHeader(player));
    stream.pipe(player).pipe(stream);
  }
  stream.on('readable', identify);
}

export function createRelay({ key, cert, origin, address, domain, nameFile, auth, crossplaySecret, port = 25565,
  maxServers = 32, perUser = 1, maxPlayers = 64, totalPlayers = 512 }) {
  if (domain) {
    if (!auth) throw Error('Missing account service');
    domain = domain.toLowerCase();
    if (address || domain.length > 226 || !domain.includes('.') ||
        !domain.split('.').every(s => /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(s))) {
      throw new Error('Set PLAYER_DOMAIN to a DNS suffix such as play.example.org without *.');
    }
  } else if (!address) {
    throw new Error('Missing player address');
  }
  const fingerprint = new X509Certificate(cert).fingerprint256.replaceAll(':', '').toLowerCase();
  const accounts = new Map();
  const routes = new Map();
  if (crossplaySecret !== undefined && (!domain || !/^[a-f0-9]{64}$/.test(crossplaySecret))) {
    throw Error('Invalid crossplay configuration');
  }
  const tokenFor = user => crossplaySecret ?
    createHmac('sha256', crossplaySecret).update('acloud/forward/' + user).digest('hex') : undefined;
  const bridge = crossplaySecret && {
    secret: crossplaySecret,
    token: host => routes.get(host)?.account.token,
  };
  const reserve = domain && reservations(nameFile, domain);
  let online = 0;
  let active = 0;

  function newAccount(user) {
    const account = { token: tokenFor(user), pending: new Map(), connections: 0, running: 0 };
    account.tls = tlsServer({ key, cert, minVersion: 'TLSv1.3', handshakeTimeout: 10000, ALPNProtocols: [ALPN] }, (socket) => {
      control(socket, (publicKey, requested) => {
        const id = domain ? labelFor(user, publicKey) : 'private';
        const original = domain ? `${id}.${domain}` : address;
        if (routes.has(original) || account.running >= perUser || online >= maxServers) {
          const reason = routes.has(original) ? 'Server already online' :
            account.running >= perUser ? 'Account server limit reached' : 'Relay full';
          socket.end(frame(0x83, Buffer.from([6]), field(reason)));
          return false;
        }
        let name = id;
        if (domain) {
          try {
            name = reserve(id, requested);
          } catch (error) {
            console.error('Could not save the player address', error.message);
            socket.end(frame(0x83, Buffer.from([6]), field('Cannot save player address')));
            return false;
          }
        }
        const host = domain ? `${name}.${domain}` : address;
        const players = new Set();
        const route = { socket, players, account };
        routes.set(original, route);
        routes.set(host, route);
        online++;
        account.running++;
        socket.once('close', () => {
          routes.delete(host);
          routes.delete(original);
          online--;
          account.running--;
          for (const player of players) player.destroy();
        });
        const max = Buffer.alloc(4);
        max.writeUInt32BE(maxPlayers);
        const join = domain && port !== 25565 ? `${host}:${port}` : host;
        socket.write(frame(0x82, field(name), field(join), max));
        return true;
      });
    });
    return account;
  }

  function accept(player, forwarding) {
    player.on('error', () => player.destroy());
    function route(host) {
      const server = routes.get(host);
      if (!server || server.socket.destroyed || server.players.size >= maxPlayers ||
          active >= totalPlayers || player.destroyed) return player.destroy();
      const { socket, players, account } = server;
      const token = randomBytes(16);
      const id = token.toString('hex');
      players.add(player);
      active++;
      account.pending.set(id, player);
      player.once('close', () => {
        active--;
        players.delete(player);
        account.pending.delete(id);
      });
      player.setTimeout(10000, () => player.destroy());
      if (!socket.write(frame(0x84, token))) player.destroy();
    }
    if (domain) routeHandshake(player, route, forwarding);
    else route(address);
  }
  const minecraft = tcpServer({ pauseOnConnect: true }, player => accept(player));
  const crossplay = bridge ? tcpServer({ pauseOnConnect: true }, player => accept(player, bridge)) : null;
  if (crossplay) crossplay.maxConnections = totalPlayers + 128;
  minecraft.maxConnections = totalPlayers + 128;

  const gateway = httpServer({ requestTimeout: 15000 }, (req, res) => {
    if (auth && req.url.startsWith('/auth/')) {
      auth.handle(req, res).catch(() => {
        if (!res.headersSent) res.writeHead(500);
        res.end();
      });
      return;
    }
    const user = domain ? auth.session(req)?.user : 'private';
    if (!user) return res.writeHead(401, { 'Cache-Control': 'no-store' }).end();
    if (domain && req.method === 'GET' && req.url === '/relay/config') {
      return res.writeHead(200, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' })
        .end(JSON.stringify({ user, domain, fingerprint, perUser, crossplay:tokenFor(user) }));
    }
    return api(req, res);
  });
  const sockets = new WebSocketServer({ noServer: true, maxPayload: 8 << 20 });
  gateway.on('upgrade', (req, socket, head) => {
    const current = auth?.session(req);
    const user = domain ? current?.user : 'private';
    const endpoint = domain ? '/relay/ws?user=' + user : '/relay/ws';
    if (!user || req.url !== endpoint || req.headers.origin !== origin ||
        sockets.clients.size >= totalPlayers + maxServers * 2 + 4 ||
        accounts.get(user)?.connections >= perUser * (maxPlayers + 1) + 4) {
      return socket.destroy();
    }
    sockets.handleUpgrade(req, socket, head, (ws) => {
      if (current) auth.track(current.id, ws);
      const account = accounts.get(user) ?? newAccount(user);
      accounts.set(user, account);
      account.connections++;
      ws.once('close', () => {
        if (--account.connections === 0) accounts.delete(user);
      });
      const stream = createWebSocketStream(ws);
      stream.on('error', () => stream.destroy());
      bindStream(stream, account);
    });
  });
  return { gateway, minecraft, crossplay };
}
