import { createSocket } from 'node:dgram';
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
import { reservations } from './names.js';
import { handshakeHost } from './routing.js';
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

async function fixture(t, options = { address: 'play.example.org:25565' }) {
  const dir = mkdtempSync(join(tmpdir(), 'relay-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  execFileSync('openssl', ['req', '-x509', '-nodes', '-newkey', 'ec', '-pkeyopt', 'ec_paramgen_curve:P-256',
    '-subj', '/CN=localhost', '-keyout', 'key', '-out', 'cert'], { cwd: dir, stdio: 'ignore' });
  const cert = readFileSync(join(dir, 'cert'));
  const origin = 'https://admin.example.org';
  const auth = options.domain ? {
    session: req => req.headers['x-test-id'] ? { user: req.headers['x-test-id'] } : null,
    track() {},
  } : null;
  const { gateway, minecraft } = createRelay({ auth, cert, key: readFileSync(join(dir, 'key')), origin, ...options });
  for (const listener of [gateway, minecraft]) {
    listener.listen(0, '127.0.0.1');
    t.after(() => listener.close());
    await once(listener, 'listening');
  }
  const url = `ws://127.0.0.1:${gateway.address().port}/relay/ws`;
  const wrong = new WebSocket(url, { origin: 'https://other.example.org' });
  await once(wrong, 'error');
  async function open(user) {
    const ws = new WebSocket(options.domain ? url + '?user=' + user : url, { origin, headers: user ? { 'X-Test-Id': user } : {} });
    t.after(() => ws.terminate());
    await once(ws, 'open');
    return createWebSocketStream(ws);
  }

  async function login(user, { publicKey, privateKey } = generateKeyPairSync('ed25519'), refused = false, name = '') {
    const socket = tls.connect({ socket: await open(user), ca: cert, servername: 'localhost', ALPNProtocols: ['soulshale-relay/1'] });
    await once(socket, 'secureConnect');
    const raw = publicKey.export({ type: 'spki', format: 'der' }).subarray(-32);
    const label = Buffer.from(name);
    socket.write(Buffer.concat([Buffer.from([0, 37 + label.length, 1, 0, 2]), raw,
      Buffer.from([label.length]), label, Buffer.alloc(1)]));
    const nonce = await frame(socket, 0x81);
    const proof = Buffer.concat([Buffer.from('soulshale-relay auth v1\0'), nonce,
      socket.exportKeyingMaterial(32, 'EXPORTER-soulshale-relay-auth')]);
    socket.write(Buffer.concat([Buffer.from([0, 65, 2]), sign(null, proof, privateKey)]));
    if (refused) {
      const reason = await frame(socket, 0x83);
      assert.equal(reason[0], 6);
      socket.destroy();
      return;
    }
    const joined = await frame(socket, 0x82);
    const start = joined[0] + 2;
    const address = joined.toString('utf8', start, start + joined[start - 1]);
    socket.write(Buffer.from([0, 9, 3, 1, 2, 3, 4, 5, 6, 7, 8]));
    assert.equal((await frame(socket, 0x86)).toString('hex'), '0102030405060708');
    return { control: socket, address };
  }
  return { minecraft, login, open, gateway };
}

test('control session, one-use player streams and reconnect', { timeout: 10000 }, async (t) => {
  const { minecraft, open, login } = await fixture(t);
  const { control, address } = await login();
  assert.equal(address, 'play.example.org:25565');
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
  (await login()).control.destroy();
});

function handshake(host, state = 1) {
  return Buffer.concat([Buffer.from([0, 0xff, 5, host.length]), Buffer.from(host), Buffer.from([99, 221, state])]);
}

test('Java status, login and transfer handshakes have bounded host fields', () => {
  for (const state of [1, 2, 3]) {
    assert.equal(handshakeHost(handshake('PLAY.Example.org.\0FML', state)), 'play.example.org');
  }
  assert.equal(handshakeHost(handshake('x.example', 4)), null);
  assert.equal(handshakeHost(handshake('x.example').subarray(0, -1)), null);
  assert.equal(handshakeHost(Buffer.alloc(200, 0xff)), null);
  assert.equal(handshakeHost(handshake('test/example.org')), null);
});

test('accounts isolate addresses, stream tokens, quotas and shutdown', { timeout: 10000 }, async (t) => {
  const { login, minecraft, open, gateway } = await fixture(t, {
    domain: 'play.example.org', port: 25567, maxPlayers: 1, maxServers: 2,
  });
  const config = `http://127.0.0.1:${gateway.address().port}/relay/config`;
  assert.equal((await fetch(config)).status, 401);
  await assert.rejects(open());
  const key = generateKeyPairSync('ed25519');
  const alice = await login('alice', key);
  await login('alice', undefined, true);
  const bob = await login('bob', key);
  await login('charlie', undefined, true);
  assert.notEqual(alice.address, bob.address);
  assert.match(alice.address, /^s-[a-f0-9]{20}\.play\.example\.org:25567$/);

  async function player(address) {
    const socket = connect(minecraft.address().port, '127.0.0.1');
    t.after(() => socket.destroy());
    const packet = handshake(address.split(':')[0]);
    const bytes = Buffer.concat([Buffer.from([packet.length]), packet, Buffer.from([1, 0])]);
    socket.write(bytes.subarray(0, 3));
    await once(socket, 'connect');
    socket.write(bytes.subarray(3));
    return { socket, bytes };
  }

  const a = await player(alice.address);
  const token = await frame(alice.control, 0x84);
  const greeting = Buffer.concat([Buffer.from('SSRSTRM1'), token]);
  const wrong = await open('bob');
  wrong.resume();
  wrong.write(greeting);
  await once(wrong, 'end');
  const stream = await open('alice');
  stream.write(greeting);
  await read(stream, 28);
  assert.deepEqual(await read(stream, a.bytes.length), a.bytes);

  for (const name of [alice.address, 'missing.play.example.org']) {
    const rejected = await player(name);
    rejected.socket.resume();
    await once(rejected.socket, 'close');
  }
  const b = await player(bob.address);
  const second = await open('bob');
  second.write(Buffer.concat([Buffer.from('SSRSTRM1'), await frame(bob.control, 0x84)]));
  await read(second, 28);
  assert.deepEqual(await read(second, b.bytes.length), b.bytes);
  const closed = once(a.socket, 'close');
  a.socket.resume();
  alice.control.destroy();
  await closed;
  second.write('still here');
  assert.equal((await read(b.socket, 10)).toString(), 'still here');
  const again = await login('alice', key);
  assert.equal(again.address, alice.address);
  again.control.destroy();
  bob.control.destroy();
});


test('short names survive downtime, keep numeric collisions stable and protect legacy addresses', t => {
  const dir = mkdtempSync(join(tmpdir(), 'names-'));
  t.after(() => rmSync(dir, { recursive: true, force: true }));
  const path = join(dir, 'server-names.json');
  const first = 's-' + '1'.repeat(20);
  const second = 's-' + '2'.repeat(20);
  const third = 's-' + '3'.repeat(20);
  const reserve = reservations(path, 'play.example.org');
  assert.equal(reserve(first, 'yummc'), 'yummc');
  assert.equal(reserve(second, 'yummc2'), 'yummc2');
  const restart = reservations(path, 'play.example.org');
  assert.equal(restart(third, 'yummc'), 'yummc3');
  assert.equal(restart(first, 'smile'), 'smile');
  assert.equal(restart(third, 'yummc'), 'yummc3');
  assert.equal(restart(second, 'yummc'), 'yummc');
  assert.equal(restart(first, 'bad.name'), 'smile');
  assert.notEqual(restart(third, first), first);
  const long = 'a'.repeat(32);
  assert.equal(restart(first, long), long);
  assert.equal(restart(second, long), 'a'.repeat(31) + '2');
});

test('both addresses route to the same server and consume only one slot', { timeout: 10000 }, async t => {
  const { login, minecraft } = await fixture(t, { domain: 'play.example.org', maxServers: 2 });
  const key = generateKeyPairSync('ed25519');
  const old = await login('alice', key);
  const closed = once(old.control, 'close');
  old.control.destroy();
  await closed;
  await new Promise(resolve => setTimeout(resolve, 50));
  const first = await login('alice', key, false, 'yummc');
  assert.equal(first.address, 'yummc.play.example.org');
  await login('alice', key, true, 'renamed');
  const second = await login('bob', key, false, 'yummc');
  assert.equal(second.address, 'yummc2.play.example.org');
  await login('tom', undefined, true, 'smile');
  for (const [host, server] of [[old.address, first], [first.address, first], [second.address, second]]) {
    const player = connect(minecraft.address().port, '127.0.0.1');
    t.after(() => player.destroy());
    const packet = handshake(host);
    player.write(Buffer.concat([Buffer.from([packet.length]), packet]));
    assert.equal((await frame(server.control, 0x84)).length, 16);
    player.destroy();
  }
  first.control.destroy();
  second.control.destroy();
});

test('Bedrock keys use only the Minecraft OpenID endpoints', () => {
  const root = 'https://authorization.franchise.minecraft-services.net/.well-known/';
  for (const path of ['keys','openid-configuration']) assert.equal(mojangTarget(root + path).href, root + path);
  for (const path of ['other','keys?redirect=1','openid-configuration/']) assert.equal(mojangTarget(root + path), null);
  assert.equal(handshakeHost(handshake('java.test\0ip\0uuid\0[]',2)),null);
});

test('Bedrock ports belong to live authenticated worlds and survive reconnects', {timeout:10000}, async t => {
  const dir = mkdtempSync(join(tmpdir(),'bedrock-'));
  t.after(()=>rmSync(dir,{recursive:true,force:true}));
  const first = 20000 + Math.floor(Math.random()*3000);
  const {login,gateway} = await fixture(t,{domain:'play.example.org',bedrock:{
    ip:'127.0.0.1',first,last:first+1,file:join(dir,'ports.json'),
  }});
  const key=generateKeyPairSync('ed25519');
  const alice=await login('alice',key);
  const bob=await login('bob');
  async function open(user,owner) {
    const url='ws://127.0.0.1:'+gateway.address().port+'/relay/bedrock?user='+user+'&host='+owner.address;
    const ws=new WebSocket(url,{origin:'https://admin.example.org',headers:{'X-Test-Id':user}});
    t.after(()=>ws.terminate());
    const [hello]=await once(ws,'message');
    assert.deepEqual([...hello.subarray(0,7)],[0,0,0,127,0,0,1]);
    return {ws,port:hello.readUInt16BE(7)};
  }
  await assert.rejects(open('bob',alice));
  const a=await open('alice',alice);
  const b=await open('bob',bob);
  assert.equal(a.port,first);
  assert.equal(b.port,first+1);
  await assert.rejects(open('alice',alice));
  const client=createSocket('udp4');
  t.after(()=>client.close());
  client.bind(0,'127.0.0.1');
  await once(client,'listening');
  const datagram=once(a.ws,'message');
  client.send(Buffer.from([1,2,3]),first,'127.0.0.1');
  const [packet]=await datagram;
  assert.equal(packet[2],1);
  assert.equal(packet.readUInt16BE(7),client.address().port);
  assert.deepEqual([...packet.subarray(9)],[1,2,3]);
  const reply=once(client,'message');
  // The other world has never heard from this peer and cannot reply.
  b.ws.send(packet);
  await new Promise(resolve=>setTimeout(resolve,30));
  packet[9]=7;
  a.ws.send(packet.subarray(0,3));
  a.ws.send(packet.subarray(3));
  assert.deepEqual([...(await reply)[0]],[7,2,3]);
  const opening=once(a.ws,'message');
  const tcp=connect(first,'127.0.0.1');
  t.after(()=>tcp.destroy());
  const [start]=await opening;
  assert.equal(start[2],2);
  const request=once(a.ws,'message');
  tcp.write('signaling');
  const [chunk]=await request;
  assert.equal(chunk[2],3);
  const response=once(tcp,'data');
  a.ws.send(chunk);
  assert.equal((await response)[0].toString(),'signaling');
  const ended=once(a.ws,'close');
  alice.control.destroy();
  await ended;
  await assert.rejects(open('alice',alice));
  const again=await login('alice',key,false,'renamed');
  assert.equal((await open('alice',again)).port,first);
});
