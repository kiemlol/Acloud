// Single-owner browser relay. The authenticated reverse proxy admits only the
// operator to the gateway. Players only ever see the separate Minecraft port.
import { createPublicKey, randomBytes, verify } from 'node:crypto';
import { createServer as httpServer } from 'node:http';
import { createServer as tcpServer } from 'node:net';
import { createServer as tlsServer } from 'node:tls';
import { WebSocketServer, createWebSocketStream } from 'ws';

const MAX_PLAYERS = 64;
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
  let key;
  let online = false;
  let length = 0;
  socket.on('readable', () => {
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
        length = 0;
        if (!key) {
          if (msg.length < 37 || msg[0] !== 1 || ![1, 2].includes(msg.readUInt16BE(1))) return socket.destroy();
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
          if (!register()) return;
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

export function createRelay({ key, cert, origin, address }) {
  const join = frame(0x82, field('private'), field(address), Buffer.from([0, 0, 0, MAX_PLAYERS]));
  const pending = new Map();
  const players = new Set();
  let owner;
  const tls = tlsServer({ key, cert, minVersion: 'TLSv1.3', handshakeTimeout: 10000, ALPNProtocols: [ALPN] }, (socket) => {
    control(socket, () => {
      if (owner) {
        socket.end(frame(0x83, Buffer.from([6]), field('Another server is online')));
        return false;
      }
      owner = socket;
      socket.once('close', () => {
        owner = undefined;
        pending.clear();
        for (const player of players) player.destroy();
      });
      socket.write(join);
      return true;
    });
  });

  const minecraft = tcpServer({ pauseOnConnect: true }, (player) => {
    if (!owner || owner.destroyed || players.size >= MAX_PLAYERS) return player.destroy();
    const token = randomBytes(16);
    const id = token.toString('hex');
    players.add(player);
    pending.set(id, player);
    player.on('error', () => player.destroy());
    player.once('close', () => {
      players.delete(player);
      pending.delete(id);
    });
    player.setTimeout(10000, () => player.destroy());
    if (!owner.write(frame(0x84, token))) player.destroy();
  });

  const gateway = httpServer(api);
  const sockets = new WebSocketServer({ noServer: true, maxPayload: 8 << 20 });
  gateway.on('upgrade', (req, socket, head) => {
    if (req.url !== '/relay/ws' || req.headers.origin !== origin || sockets.clients.size >= MAX_PLAYERS + 4) {
      return socket.destroy();
    }
    sockets.handleUpgrade(req, socket, head, (ws) => {
      const stream = createWebSocketStream(ws);
      stream.on('error', () => stream.destroy());
      const timer = setTimeout(() => stream.destroy(), 10000);
      ws.once('close', () => clearTimeout(timer));
      let first;
      function identify() {
        first ??= stream.read(1);
        if (!first) return;
        if (first[0] === 0x16) {
          stream.unshift(first);
          stream.off('readable', identify);
          clearTimeout(timer);
          tls.emit('connection', stream);
          return;
        }
        const rest = stream.read(23);
        if (!rest) return;
        const greeting = Buffer.concat([first, rest]);
        stream.off('readable', identify);
        clearTimeout(timer);
        if (!greeting.subarray(0, 8).equals(Buffer.from('SSRSTRM1'))) return stream.destroy();
        const id = greeting.subarray(8).toString('hex');
        const player = pending.get(id);
        if (!player || player.destroyed) return stream.destroy();
        pending.delete(id);
        player.setTimeout(0);
        player.once('close', () => stream.destroy());
        stream.once('close', () => player.destroy());
        stream.write(proxyHeader(player));
        stream.pipe(player).pipe(stream);
      }
      stream.on('readable', identify);
    });
  });
  return { gateway, minecraft };
}
