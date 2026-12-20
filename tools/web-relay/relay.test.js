import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { generateKeyPairSync, sign } from 'node:crypto';
import { once } from 'node:events';
import { mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { connect } from 'node:net';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import test from 'node:test';
import tls from 'node:tls';
import { WebSocket, createWebSocketStream } from 'ws';
import { createRelay, mojangTarget } from './relay.js';

test('the API forwards only known Minecraft endpoints', () => {
  const valid = 'https://sessionserver.mojang.com/session/minecraft/hasJoined?username=Steve&serverId=a';
  assert.equal(mojangTarget(valid).href, valid);
  assert.ok(mojangTarget('https://api.minecraftservices.com/publickeys'));
  for (const url of ['http://api.minecraftservices.com/publickeys', 'https://api.minecraftservices.com:9999/publickeys',
    'https://api.minecraftservices.com@other.org/publickeys', 'https://sessionserver.mojang.com/redirect', 'bad']) {
    assert.equal(mojangTarget(url), null);
  }
});

async function read(stream, size) {
  for (;;) {
    const data = stream.read(size);
    if (data) return data;
    await once(stream, 'readable');
  }
}

async function frame(stream, kind) {
  const length = (await read(stream, 2)).readUInt16BE();
  const data = await read(stream, length);
  assert.equal(data[0], kind);
  return data.subarray(1);
}

test('control session, one-use player streams and reconnect', { timeout: 10000 }, async (t) => {
  const dir = mkdtempSync(join(tmpdir(), 'relay-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  execFileSync('openssl', ['req', '-x509', '-nodes', '-newkey', 'ec', '-pkeyopt', 'ec_paramgen_curve:P-256',
    '-subj', '/CN=localhost', '-keyout', 'key', '-out', 'cert'], { cwd: dir, stdio: 'ignore' });
  const cert = readFileSync(join(dir, 'cert'));
  const origin = 'https://admin.example.org';
  const address = 'play.example.org:25565';
  const { gateway, minecraft } = createRelay({ cert, key: readFileSync(join(dir, 'key')), origin, address });
  for (const listener of [gateway, minecraft]) {
    listener.listen(0, '127.0.0.1');
    t.after(() => listener.close());
    await once(listener, 'listening');
  }
  const url = `ws://127.0.0.1:${gateway.address().port}/relay/ws`;
  const wrong = new WebSocket(url, { origin: 'https://other.example.org' });
  await once(wrong, 'error');
  async function open() {
    const ws = new WebSocket(url, { origin });
    t.after(() => ws.terminate());
    await once(ws, 'open');
    return createWebSocketStream(ws);
  }

  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  async function login() {
    const socket = tls.connect({ socket: await open(), ca: cert, servername: 'localhost', ALPNProtocols: ['soulshale-relay/1'] });
    await once(socket, 'secureConnect');
    const raw = publicKey.export({ type: 'spki', format: 'der' }).subarray(-32);
    socket.write(Buffer.concat([Buffer.from([0, 37, 1, 0, 2]), raw, Buffer.alloc(2)]));
    const nonce = await frame(socket, 0x81);
    const proof = Buffer.concat([Buffer.from('soulshale-relay auth v1\0'), nonce,
      socket.exportKeyingMaterial(32, 'EXPORTER-soulshale-relay-auth')]);
    socket.write(Buffer.concat([Buffer.from([0, 65, 2]), sign(null, proof, privateKey)]));
    assert.ok((await frame(socket, 0x82)).includes(address));
    socket.write(Buffer.from([0, 9, 3, 1, 2, 3, 4, 5, 6, 7, 8]));
    assert.equal((await frame(socket, 0x86)).toString('hex'), '0102030405060708');
    return socket;
  }
  const control = await login();
  const player = connect(minecraft.address().port, '127.0.0.1');
  t.after(() => player.destroy());
  player.write('hello');
  const token = await frame(control, 0x84);
  const stream = await open();
  stream.write('S');
  stream.write(Buffer.concat([Buffer.from('SRSTRM1'), token]));
  const header = await read(stream, 28);
  assert.equal(header.subarray(0, 20).toString('hex'), '0d0a0d0a000d0a515549540a2111000c7f000001');
  assert.equal(header.readUInt16BE(24), player.localPort);
  assert.equal((await read(stream, 5)).toString(), 'hello');
  stream.write('world');
  assert.equal((await read(player, 5)).toString(), 'world');
  const replay = await open();
  replay.resume();
  replay.write(Buffer.concat([Buffer.from('SSRSTRM1'), token]));
  await once(replay, 'end');
  const closed = once(player, 'close');
  control.destroy();
  await closed;
  (await login()).destroy();
});
