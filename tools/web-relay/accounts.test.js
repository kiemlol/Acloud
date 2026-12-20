import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { once } from 'node:events';
import { execFileSync } from 'node:child_process';
import { hashSync } from 'bcryptjs';
import { WebSocket } from 'ws';
import { openAccounts, authentication, resetPassword } from './accounts.js';
import { createRelay } from './relay.js';

const origin = 'https://panel.example.org';
const password = 'legacy password';
const user = 'admin';
const cookie = response => response.headers.get('set-cookie').split(';')[0];

async function site(t) {
  const dir = mkdtempSync(join(tmpdir(), 'session-'));
  const legacy = join(dir, 'accounts.caddy');
  const file = join(dir, 'db');
  writeFileSync(legacy, 'admin ' + hashSync(password, 4) + '\n');
  let now = Date.now();
  const db = openAccounts(file, legacy);
  const auth = authentication(db, origin, () => now);
  const cert = execFileSync('openssl', ['req', '-x509', '-nodes', '-newkey', 'ec', '-pkeyopt',
    'ec_paramgen_curve:P-256', '-subj', '/CN=localhost', '-keyout', join(dir, 'key')], { stdio:['ignore','pipe','ignore'] });
  const { gateway } = createRelay({ cert, origin, domain:'play.example.org', auth });
  gateway.listen(0, '127.0.0.1');
  await once(gateway, 'listening');
  t.after(() => {
    gateway.close();
    gateway.closeAllConnections();
    auth.close();
    rmSync(dir, { recursive:true, force:true });
  });
  const base = 'http://127.0.0.1:' + gateway.address().port;
  const post = (action, body, cookie = '', from = origin) => fetch(base + '/auth/' + action, {
    method:'POST', body:JSON.stringify(body), headers:{ cookie, origin:from, 'content-type':'application/json' },
  });
  const config = (cookie = '') => fetch(base + '/relay/config', {headers:{ cookie, 'X-Acloud-User':'admin' }});
  const ws = (cookie, who) => new WebSocket(base.replace('http:', 'ws:') + '/relay/ws?user=' + who,
    { origin, headers:{ cookie, 'X-Acloud-User':'admin' } });
  return { post, config, ws, db, legacy, file, advance:ms => { now += ms; } };
}

test('legacy sign-in, cookie persistence, expiration and spoofed headers', async t => {
  const { config, post, file, legacy, advance } = await site(t);
  assert.equal((await config()).status, 401);
  assert.equal((await post('login', {user, password}, '', 'https://elsewhere.org')).status, 403);
  const login = await post('login', {user, password, remember:true});
  assert.equal(login.status, 200);
  assert.match(login.headers.get('set-cookie'), /Path=\/; Secure; HttpOnly; SameSite=Lax; Max-Age=2592000/);
  const token = cookie(login);
  const again = authentication(openAccounts(file, legacy), origin);
  assert.equal(again.session({headers:{cookie:token}}).user, user);
  again.close();
  advance(29 * 86400000);
  assert.equal((await config(token)).status, 200);
  advance(86400000);
  assert.equal((await config(token)).status, 401);
});

test('registration, logout on other devices, session rotation and password recovery', async t => {
  const { config, post, db, file, legacy } = await site(t);
  const body = {user:'alice', password};
  const registration = await post('register', body);
  assert.equal(registration.status, 200);
  assert.doesNotMatch(registration.headers.get('set-cookie'), /Max-Age/);
  assert.equal((await (await config(cookie(registration))).json()).user, 'alice');
  assert.equal((await post('register', body)).status, 409);
  assert.equal((await post('register', {user:'../', password})).status, 400);
  assert.equal((await post('register', {user:'test',password:'short'})).status, 400);
  const a = cookie(await post('login', {user,password}));
  const b = cookie(await post('login', {user,password}));
  assert.equal((await post('others', {user}, a)).status, 200);
  assert.equal((await config(b)).status, 401);
  const c = cookie(await post('login', {user,password}));
  const next = 'new password for test';
  assert.equal((await post('password', {user,password:'wrong',next}, a)).status, 401);
  const changed = await post('password', {user,password,next}, a);
  assert.equal(changed.status, 200);
  const fresh = cookie(changed);
  assert.equal((await config(a)).status, 401);
  assert.equal((await config(c)).status, 401);
  assert.equal((await config(fresh)).status, 200);
  openAccounts(file, legacy).close();
  assert.equal((await post('login', {user,password})).status, 401);
  assert.equal((await post('logout', {user}, fresh)).status, 200);
  assert.equal((await config(fresh)).status, 401);
  const d = cookie(await post('login', {user,password:next}));
  await resetPassword(db, user, password);
  assert.equal((await config(d)).status, 401);
  assert.equal((await post('login', {user,password})).status, 200);
  assert.equal((await config(cookie(registration))).status, 200);
});

test('websocket identity follows the session and revocation closes live streams', {timeout:8000}, async t => {
  const { post, ws } = await site(t);
  const token = cookie(await post('login', {user,password}));
  await once(ws('', user), 'error');
  await once(ws(token, 'bob'), 'error');
  const active = ws(token, user);
  await once(active, 'open');
  const closed = once(active, 'close');
  await post('logout', {user}, token);
  await closed;
});
