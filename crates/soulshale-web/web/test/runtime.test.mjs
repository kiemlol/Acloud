// The browser server sends Mojang's session checks only through the operator's relays, and
// only the server confirms a save.
//
//   node --test crates/soulshale-web/web/test/runtime.test.mjs

import assert from 'node:assert/strict';
import test from 'node:test';

import { confirmsSave, discoverRelay, operatorApiRelay } from '../runtime.js';

test('only the operator relays answer session checks', () => {
  const production = 'https://tunnel.soulshale.org:25581/fetch?url=';
  assert.equal(operatorApiRelay(production, false), production);
  for (const other of [
    'https://eu1.relays.tunnel.soulshale.org:25581/fetch?url=',
    'https://evil.example:25581/fetch?url=',
    'https://tunnel.soulshale.org.evil.example:25581/fetch?url=',
    'http://tunnel.soulshale.org:25581/fetch?url=',
    'https://tunnel.soulshale.org:25581/other?url=',
    'https://user@evil.example/fetch?url=',
    'not a url',
  ]) {
    assert.equal(operatorApiRelay(other, false), '', other);
  }
  assert.equal(operatorApiRelay('', false), '');
  // A developer page (localhost) may use a local relay.
  assert.equal(operatorApiRelay('http://127.0.0.1:25581/fetch?url=', true), 'http://127.0.0.1:25581/fetch?url=');
});

test('only the server confirms a save', () => {
  assert.ok(confirmsSave('[12:00:01] [Server thread/INFO]: Saving the game\n[12:00:02] [Server thread/INFO]: Saved the game\n'));
  assert.ok(confirmsSave('[12:00:02] [Server thread/INFO]: Saved the game'));
  assert.ok(confirmsSave('[12:00:02] [Storage IO/INFO]: System chat: Saved the game\n'));
  assert.ok(!confirmsSave('[12:00:02] [Server thread/INFO]: <Alex> Saved the game\n'));
  assert.ok(!confirmsSave('[12:00:02] [Server thread/INFO]: <Alex> ]: Saved the game\n'));
  assert.ok(!confirmsSave('[12:00:02] [Server thread/INFO]: Saved the game, said Alex\n'));
  assert.ok(!confirmsSave('[12:00:02] [Server thread/INFO]: System chat: <Alex> Saved the game\n'));
});

test('gateway discovery ignores foreign hosts and skips failed pings', async (t) => {
  const host = 'eu2.relays.tunnel.soulshale.org';
  const urls = [];
  t.mock.method(globalThis, 'fetch', async (url) => {
    urls.push(url);
    if (url.endsWith('/relays')) return Response.json({ relays: [
      { host: 'eu1.relays.tunnel.soulshale.org' },
      { host: host + '.example.org' }, { host: 'evil.example' }, { host },
    ] });
    return new Response('', { status: url.includes(host) ? 200 : 503 });
  });
  assert.equal(await discoverRelay(), host);
  assert.deepEqual(urls, [
    'https://tunnel.soulshale.org:25581/relays',
    'https://eu1.relays.tunnel.soulshale.org:25581/ping',
    `https://${host}:25581/ping`,
  ]);
});

test('discovery failure leaves the shared gateway available', async (t) => {
  t.mock.method(globalThis, 'fetch', async () => { throw new Error('offline'); });
  assert.equal(await discoverRelay(), null);
});

test('a private deployment avoids public discovery and captcha requests', async (t) => {
  const rt = await import('../runtime.js?private');
  const fetch = t.mock.method(globalThis, 'fetch', () => assert.fail('unexpected request'));
  const location = new URL('https://admin.example.org/?gateway=wss://evil.example');
  globalThis.location = location;
  t.after(() => { delete globalThis.location; });
  assert.throws(() => rt.init({ relayFingerprint: 'not a fingerprint' }), { code: 'relay' });
  rt.init({ relayFingerprint: 'a'.repeat(64) });
  assert.equal(await rt.discoverRelay(), null);
  assert.equal(await rt.tunnel.captcha('unused'), null);
  assert.equal(fetch.mock.callCount(), 0);
});
