import { readFileSync } from 'node:fs';
import { X509Certificate } from 'node:crypto';
import { join } from 'node:path';
import { createRelay } from './relay.js';

function limit(name, fallback, max = 65535) {
  const value = Number(process.env[name] ?? fallback);
  if (!Number.isInteger(value) || value < 1 || value > max) throw new Error(`Invalid ${name}`);
  return value;
}

const { ORIGIN: origin, PUBLIC_HOST, PLAYER_DOMAIN: domain } = process.env;
if (!origin || new URL(origin).origin !== origin || !origin.startsWith('https://') ||
    Boolean(PUBLIC_HOST) === Boolean(domain) || (PUBLIC_HOST && !/^[a-zA-Z0-9.-]{1,249}$/.test(PUBLIC_HOST))) {
  throw new Error('Set ORIGIN=https://web.example.org and either PLAYER_DOMAIN (multi-user) or PUBLIC_HOST (private)');
}
const cert = readFileSync('cert.pem');
const key = readFileSync('key.pem');
const port = limit('PLAYER_PORT', 25565);
const address = domain ? undefined : `${PUBLIC_HOST}:${port}`;
let auth;
if (domain) {
  const { openAccounts, authentication } = await import('./accounts.js');
  const file = join(process.env.STATE_DIRECTORY || '.', 'accounts.sqlite');
  auth = authentication(openAccounts(file, 'accounts.caddy'), origin);
}
const { CROSSPLAY_SECRET_FILE } = process.env;
const { gateway, minecraft, crossplay } = createRelay({
  crossplaySecret: CROSSPLAY_SECRET_FILE ? readFileSync(CROSSPLAY_SECRET_FILE, 'utf8').trim() : undefined,
  key, cert, origin, domain, address, port, auth,
  nameFile: join(process.env.STATE_DIRECTORY || '.', 'server-names.json'),
  maxServers: limit('MAX_SERVERS', 32, 10000),
  perUser: limit('SERVERS_PER_USER', 1, 100),
  maxPlayers: limit('PLAYERS_PER_SERVER', 64),
  totalPlayers: limit('TOTAL_PLAYERS', 512),
});
crossplay?.listen(limit('CROSSPLAY_PORT', 25579), '127.0.0.1');
gateway.listen(limit('GATEWAY_PORT', 25581), '127.0.0.1');
minecraft.listen(port, '0.0.0.0');
console.log('Player address:', address ?? `*.${domain}:${port}`);
console.log('Relay fingerprint:', new X509Certificate(cert).fingerprint256.replaceAll(':', '').toLowerCase());
