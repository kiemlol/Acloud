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

test('mobile defaults scale with the browser estimate and never assume all CPU threads are available', async () => {
  const { devicePlan } = await import('../runtime.js');
  const mobile = (memoryGiB, cores = 8) => devicePlan({ mobile: true, memoryGiB, cores });
  assert.deepEqual(mobile(null), { compact: true, memoryMiB: 512, cores: 1 });
  assert.equal(mobile(2).memoryMiB, 512);
  assert.deepEqual(mobile(4), { compact: true, memoryMiB: 1024, cores: 2 });
  assert.deepEqual(mobile(8), { compact: true, memoryMiB: 1536, cores: 3 });
  assert.equal(mobile(8, 2).cores, 1);
  assert.deepEqual(devicePlan({ mobile: false, cores: 32, memoryGiB: 16 }),
    { compact: false, memoryMiB: 1024, cores: 8 });
});

test('a manual RAM choice changes the live budget and remains bounded', async () => {
  const { defaults } = await import('../runtime.js');
  assert.equal(defaults({ memoryMiB: 512 }).budgetMiB, 480);
  assert.equal(defaults({ memoryMiB: 2048 }).budgetMiB, 2016);
  assert.throws(() => defaults({ memoryMiB: 4096 }), { code: 'memory' });
});

test('the dashboard refuses invalid account folders', async () => {
  const rt = await import('../runtime.js?account');
  for (const account of ['', '../other', 'user/account', 'a'.repeat(49)]) {
    assert.throws(() => rt.init({ account }), { code:'account' });
  }
});

test('manual CPU choices span all reported threads and preserve wasm32 stack space', async (t) => {
  const { defaults, start } = await import('../runtime.js');
  const original = Object.getOwnPropertyDescriptor(navigator, 'hardwareConcurrency');
  t.after(() => {
    if (original) Object.defineProperty(navigator, 'hardwareConcurrency', original);
    else delete navigator.hardwareConcurrency;
  });
  const report = value => Object.defineProperty(navigator, 'hardwareConcurrency', { value, configurable: true });
  for (const total of [1, 2, 8, 12, 16]) {
    report(total);
    for (const memoryMiB of [512, 1024, 1536, 2048]) {
      assert.equal(defaults({ memoryMiB }).maxCores, total);
      let previous = 0;
      for (let cores = 1; cores <= total; cores++) {
        const plan = defaults({ memoryMiB, cores });
        assert.equal(plan.cores, cores);
        assert.ok(plan.pages > previous && plan.pages <= 65536);
        assert.equal(plan.budgetMiB, memoryMiB - 32);
        previous = plan.pages;
      }
      assert.throws(() => defaults({ memoryMiB, cores: total + 1 }), { code: 'cores' });
    }
  }
  report(12);
  for (const cores of [0, -1, 1.2, '2', 13, NaN]) {
    await assert.rejects(start('unused', { memoryMiB: 512, cores }), { code: 'cores' });
  }
  for (const missing of [0, undefined, NaN, 1.5]) {
    report(missing);
    assert.equal(defaults().maxCores, 1);
  }
  report(128);
  for (const memoryMiB of [512, 1024, 1536, 2048]) {
    const { maxCores } = defaults({ memoryMiB });
    assert.ok(defaults({ memoryMiB, cores: maxCores }).pages <= 65536);
    assert.throws(() => defaults({ memoryMiB, cores: maxCores + 1 }), { code: 'cores' });
  }
});

test('the browser sends a short DNS label for the display name', async () => {
  const { serverLabel } = await import('../runtime.js');
  assert.equal(serverLabel('Smile'), 'smile');
  assert.equal(serverLabel('  Đảo Rồng 🐉 2026 !'), 'dao-rong-2026');
  assert.equal(serverLabel('🎮'), 'mc');
  assert.equal(serverLabel('A'.repeat(31) + ' B'), 'a'.repeat(31));
});
