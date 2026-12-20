import { DatabaseSync } from 'node:sqlite';
import { readFileSync } from 'node:fs';
import { createHash, randomBytes, scrypt, timingSafeEqual } from 'node:crypto';
import { promisify } from 'node:util';
import { compare } from 'bcryptjs';

const derive = promisify(scrypt);
const digest = value => createHash('sha256').update(value).digest('hex');
const username = /^[a-z0-9_-]{1,48}$/;
const day = 86400;
const cookie = '__Host-acloud';
const busy = 'Quá nhiều yêu cầu. Vui lòng thử lại sau.';
const expired = 'Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.';
const validPassword = p => typeof p === 'string' && p.length >= 12 && Buffer.byteLength(p) <= 256;
const passwordHint = 'Mật khẩu cần ít nhất 12 ký tự và tối đa 256 byte.';

async function secret(password, salt = randomBytes(16).toString('hex')) {
  const key = await derive(password, salt, 64, { N: 32768, r: 8, p: 3, maxmem: 64 << 20 });
  return salt + ':' + key.toString('hex');
}

async function matches(password, stored) {
  // Import legacy Caddy bcrypt hashes without ever needing the plaintext.
  if (stored.startsWith('$2')) return Buffer.byteLength(password) <= 72 && compare(password, stored);
  return timingSafeEqual(Buffer.from(stored), Buffer.from(await secret(password, stored.split(':')[0])));
}

export function openAccounts(path, legacy) {
  const db = new DatabaseSync(path);
  db.exec(`PRAGMA busy_timeout=3000;
    CREATE TABLE IF NOT EXISTS users(name TEXT PRIMARY KEY, secret TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS sessions(
      id INTEGER PRIMARY KEY AUTOINCREMENT, token TEXT UNIQUE NOT NULL,
      user TEXT NOT NULL REFERENCES users(name), expires INTEGER NOT NULL, remember INTEGER NOT NULL);
    CREATE INDEX IF NOT EXISTS by_user ON sessions(user);
    CREATE INDEX IF NOT EXISTS by_expiry ON sessions(expires);`);
  if (legacy) {
    const insert = db.prepare('INSERT OR IGNORE INTO users VALUES (?,?)');
    for (const row of readFileSync(legacy, 'utf8').trim().split(/\r?\n/)) {
      const [name, hash] = row.trim().split(/\s+/);
      if (!username.test(name) || !/^\$2[aby]\$\d\d\$[./A-Za-z0-9]{53}$/.test(hash || '')) {
        throw Error('Invalid legacy account. Refusing to start.');
      }
      insert.run(name, hash);
    }
  }
  return db;
}

function transaction(db, fn) {
  db.exec('BEGIN IMMEDIATE');
  try {
    const value = fn();
    db.exec('COMMIT');
    return value;
  } catch (error) {
    db.exec('ROLLBACK');
    throw error;
  }
}

export async function resetPassword(db, name, password) {
  if (!username.test(name) || !validPassword(password)) throw Error(passwordHint);
  const hash = await secret(password);
  transaction(db, () => {
    if (!db.prepare('UPDATE users SET secret=? WHERE name=?').run(hash, name).changes) throw Error('Unknown user');
    db.prepare('DELETE FROM sessions WHERE user=?').run(name);
  });
}

async function payload(req) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    if ((size += chunk.length) > 4096) return null;
    chunks.push(chunk);
  }
  try { return JSON.parse(Buffer.concat(chunks)); } catch { return null; }
}

export function authentication(db, origin, now = Date.now) {
  const byToken = db.prepare('SELECT id,user,expires,remember FROM sessions WHERE token=? AND expires>?');
  const byName = db.prepare('SELECT secret FROM users WHERE name=?');
  const alive = db.prepare('SELECT 1 FROM sessions WHERE id=? AND expires>?');
  const sockets = new Map();
  const attempts = new Map();
  let computing = 0;

  function session(req) {
    const token = req.headers.cookie?.match(/(?:^|;\s*)__Host-acloud=([a-f0-9]{64})(?:;|$)/)?.[1];
    return token && byToken.get(digest(token), now());
  }
  function track(id, ws) {
    sockets.set(ws, id);
    ws.once('close', () => sockets.delete(ws));
  }
  function revoke() {
    const checked = new Map();
    for (const [ws, id] of sockets) {
      if (!checked.has(id)) checked.set(id, alive.get(id, now()));
      if (!checked.get(id)) ws.terminate();
    }
  }
  const clock = setInterval(() => {
    for (const [key, entry] of attempts) if (entry.until <= now()) attempts.delete(key);
    db.prepare('DELETE FROM sessions WHERE expires<=?').run(now());
    revoke();
  }, 15000).unref();

  function allowed(key, limit) {
    let entry = attempts.get(key);
    if (!entry || entry.until <= now()) {
      if (attempts.size >= 10000) return false;
      entry = { until: now() + 60000, count: 0 };
      attempts.set(key, entry);
    }
    return ++entry.count <= limit;
  }
  function setCookie(res, value, age) {
    res.setHeader('Set-Cookie', cookie + '=' + value + '; Path=/; Secure; HttpOnly; SameSite=Lax' +
      (age == null ? '' : '; Max-Age=' + age));
  }
  function issue(res, user, remember, current) {
    const token = randomBytes(32).toString('hex');
    const age = remember ? 30 * day : day;
    const expires = now() + age * 1000;
    if (current) {
      db.prepare('UPDATE sessions SET token=?,expires=? WHERE id=?').run(digest(token), expires, current.id);
    } else {
      db.prepare('INSERT INTO sessions(token,user,expires,remember) VALUES(?,?,?,?)')
        .run(digest(token), user, expires, Number(remember));
      db.prepare('DELETE FROM sessions WHERE user=? AND id NOT IN (SELECT id FROM sessions WHERE user=? ORDER BY id DESC LIMIT 20)').run(user, user);
    }
    setCookie(res, token, remember ? age : null);
  }

  async function handle(req, res) {
    res.setHeader('Cache-Control', 'no-store');
    const send = (status, error) => res.writeHead(status, { 'Content-Type': 'application/json' })
      .end(JSON.stringify(error ? { error } : { ok: true }));
    const current = session(req);
    if (req.method === 'GET' && req.url === '/auth/check') {
      return current ? send(200) : res.writeHead(302, { Location: '/login.html' }).end();
    }
    if (req.method !== 'POST' || req.headers.origin !== origin ||
        req.headers['content-type']?.split(';')[0] !== 'application/json') return send(403, 'Yêu cầu không hợp lệ.');
    const action = req.url;
    const entering = action === '/auth/login' || action === '/auth/register';
    if (!entering && !current) return send(401, expired);
    const body = await payload(req);
    if (!body || typeof body !== 'object') return send(400, 'Dữ liệu không hợp lệ.');
    if (!entering && (body.user !== current.user || session(req)?.id !== current.id)) return send(401, expired);
    if (action === '/auth/logout' || action === '/auth/others') {
      if (action === '/auth/logout') {
        db.prepare('DELETE FROM sessions WHERE id=?').run(current.id);
        setCookie(res, '', 0);
      } else {
        db.prepare('DELETE FROM sessions WHERE user=? AND id<>?').run(current.user, current.id);
      }
      revoke();
      return send(200);
    }
    if (!entering && action !== '/auth/password') return send(404, 'Không tìm thấy.');
    const ip = req.headers['x-acloud-ip'] || req.socket.remoteAddress;
    const register = action === '/auth/register';
    if (computing >= 4 || !allowed(ip, 30) || (register && !allowed('reg:' + ip, 5))) return send(429, busy);
    const { user, password, next } = body;
    if (typeof user !== 'string' || !username.test(user) || (register && user.length < 3)) {
      return send(400, 'Dùng chữ thường a–z, số, dấu gạch ngang hoặc gạch dưới.');
    }
    if (typeof password !== 'string' || Buffer.byteLength(password) > 256) return send(400, passwordHint);
    if ((register && !validPassword(password)) || (!entering && !validPassword(next))) return send(400, passwordHint);
    const previous = byName.get(user)?.secret;
    computing++;
    try {
      if (register) {
        if (previous || ['admin','root','system','local'].includes(user)) return send(409, 'Tên đăng nhập đã được sử dụng.');
        const hash = await secret(password);
        if (!db.prepare('INSERT OR IGNORE INTO users VALUES(?,?)').run(user, hash).changes) return send(409, 'Tên đăng nhập đã được sử dụng.');
      } else {
        if (!previous) await secret(password);
        if (!previous || !await matches(password, previous)) return send(401, 'Tên đăng nhập hoặc mật khẩu chưa đúng.');
        const replacement = !entering || previous.startsWith('$2') ? await secret(entering ? password : next) : null;
        if (byName.get(user)?.secret !== previous || (!entering && session(req)?.id !== current.id)) return send(401, expired);
        if (!entering) {
          transaction(db, () => {
            db.prepare('UPDATE users SET secret=? WHERE name=?').run(replacement, user);
            db.prepare('DELETE FROM sessions WHERE user=? AND id<>?').run(user, current.id);
            issue(res, user, !!current.remember, current);
          });
          revoke();
          return send(200);
        }
        if (replacement) db.prepare('UPDATE users SET secret=? WHERE name=?').run(replacement, user);
      }
      transaction(db, () => {
        if (current) db.prepare('DELETE FROM sessions WHERE id=?').run(current.id);
        issue(res, user, body.remember === true);
      });
      revoke();
      return send(200);
    } finally { computing--; }
  }
  return { session, track, handle, close() { clearInterval(clock); db.close(); } };
}
