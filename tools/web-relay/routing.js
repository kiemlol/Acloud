// The first Java Edition packet carries the host the player typed. Read only
// that packet, then put its exact bytes back for the Rust server.
const MAX_HANDSHAKE = 2048;

export function handshakeHost(packet) {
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

  if (varint() !== 0 || varint() === null) return null;
  const size = varint();
  if (!size || size > 1020 || offset + size + 3 > packet.length) return null;
  // Modded clients can append NUL-delimited metadata to the address.
  const fields = packet.toString('latin1', offset, offset + size).split('\0');
  if (fields.length > 2 && !(fields.length === 3 && /^FML\d*$/.test(fields[1]) && !fields[2])) return null;
  const host = fields[0];
  if (!/^[a-zA-Z0-9.-]{1,254}$/.test(host)) return null;
  offset += size + 2; // string bytes and unsigned big-endian port
  if (![1, 2, 3].includes(varint()) || offset !== packet.length) return null;
  return host.toLowerCase().replace(/\.$/, '');
}

export function routeHandshake(player, route) {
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
      if (size > MAX_HANDSHAKE || (!complete && prefix.length === 3)) return player.destroy();
    }
    if (!size) return player.destroy();
    const packet = player.read(size);
    if (!packet) return;
    if (packet.length !== size) return player.destroy();
    clearTimeout(deadline);
    player.off('readable', identify);
    const host = handshakeHost(packet);
    if (!host) return player.destroy();
    player.unshift(Buffer.concat([Buffer.from(prefix), packet]));
    route(host);
  }
  player.on('readable', identify);
}
