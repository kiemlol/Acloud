import { isIP } from 'node:net';

// The first Java Edition packet carries the host the player typed. Read only
// that packet, then put its exact bytes back for the Rust server.
const MAX_HANDSHAKE = 2048;

function encode(n) {
  return Buffer.from(n < 128 ? [n] : [128 | (n & 127), n >> 7]);
}

function inspectHandshake(packet, bridge) {
  let offset = 0;
  function varint() {
    let value = 0;
    for (let shift = 0; shift <= 28; shift += 7) {
      const byte = packet[offset++];
      if (byte === undefined || (shift === 28 && byte > 15)) return null;
      value += (byte & 127) * 2 ** shift;
      if (!(byte & 128)) return value;
    }
    return null;
  }

  if (varint() !== 0) return null;
  // Velocity targets 26.3, the protocol shared with Geyser. Rust translates to 26.4.1.
  const protocol = varint();
  if (protocol === null || (bridge && protocol !== 777)) return null;
  const start = offset;
  const size = varint();
  if (!size || size > (bridge ? 16000 : 1020) || offset + size + 3 > packet.length) return null;
  // Modded clients can append NUL-delimited metadata to the address.
  const fields = packet.toString('utf8', offset, offset + size).split('\0');
  const [host, ip, uuid, raw] = fields;
  if (!/^[a-zA-Z0-9.-]{1,254}$/.test(host)) return null;
  offset += size + 2; // string bytes and unsigned big-endian port
  const intent = varint();
  if (![1, 2, 3].includes(intent) || offset !== packet.length) return null;
  const name = host.toLowerCase().replace(/\.$/, '');
  if (!bridge) {
    // Never accept forwarded identities on the public Java socket.
    if (fields.length > 2 && !(fields.length === 3 && /^FML\d*$/.test(ip) && !uuid)) return null;
    return { name, packet };
  }
  if (intent !== 2 || fields.length !== 4 || !isIP(ip) || !/^[a-fA-F0-9]{32}$/.test(uuid)) return null;
  let props;
  try { props = JSON.parse(raw); } catch { return null; }
  if (!Array.isArray(props) || props.length > 16) return null;
  const guards = props.filter(p => p?.name === 'bungeeguard-token');
  if (guards.length !== 1 || guards[0].value !== bridge.secret) return null;
  const token = bridge.token(name);
  if (!token) return null;
  // A browser must never receive the shared Velocity credential, another
  // tenant's token, or a player's IP address. Only relay skin properties.
  const profile = props.filter(p => p?.name === 'textures' && typeof p.value === 'string');
  profile.push({name:'bungeeguard-token',value:token});
  const address = Buffer.from([name,'127.0.0.1',uuid,JSON.stringify(profile)].join('\0'));
  if (address.length > 16000) return null;
  return { name, packet: Buffer.concat([packet.subarray(0,start), encode(address.length),
    address, packet.subarray(-3)]) };
}

export function handshakeHost(packet) {
  return inspectHandshake(packet)?.name ?? null;
}

export function routeHandshake(player, route, bridge) {
  const prefix = [];
  let size = 0;
  let complete = false;
  const deadline = setTimeout(() => player.destroy(), 5000);
  player.once('close', () => clearTimeout(deadline));
  function identify() {
    while (!complete) {
      const byte = player.read(1);
      if (!byte) return;
      size += (byte[0] & 127) * 2 ** (7 * prefix.length);
      prefix.push(byte[0]);
      complete = !(byte[0] & 128);
      if (size > (bridge ? 16383 : MAX_HANDSHAKE) || (!complete && prefix.length === 3)) return player.destroy();
    }
    if (!size) return player.destroy();
    const packet = player.read(size);
    if (!packet) return;
    if (packet.length !== size) return player.destroy();
    clearTimeout(deadline);
    player.off('readable', identify);
    const result = inspectHandshake(packet, bridge);
    if (!result) return player.destroy();
    player.unshift(Buffer.concat([bridge ? encode(result.packet.length) : Buffer.from(prefix), result.packet]));
    route(result.name);
  }
  player.on('readable', identify);
}
