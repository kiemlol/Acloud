import { readFileSync } from 'node:fs';
import { X509Certificate } from 'node:crypto';
import { createRelay } from './relay.js';

const { ORIGIN, PUBLIC_HOST, PLAYER_PORT = '25565', GATEWAY_PORT = '25581' } = process.env;
if (!ORIGIN || new URL(ORIGIN).origin !== ORIGIN || !ORIGIN.startsWith('https://') ||
    !/^[a-zA-Z0-9.-]{1,249}$/.test(PUBLIC_HOST ?? '') || !(Number(PLAYER_PORT) > 0 && Number(PLAYER_PORT) <= 65535)) {
  throw new Error('Set ORIGIN=https://web.example.org and PUBLIC_HOST=play.example.org (IPv4 or DNS)');
}
const cert = readFileSync('cert.pem');
const key = readFileSync('key.pem');
const address = `${PUBLIC_HOST}:${Number(PLAYER_PORT)}`;
const { gateway, minecraft } = createRelay({ key, cert, origin: ORIGIN, address });
gateway.listen(Number(GATEWAY_PORT), '127.0.0.1');
minecraft.listen(Number(PLAYER_PORT), '0.0.0.0');
console.log('Player address:', address);
console.log('Relay fingerprint:', new X509Certificate(cert).fingerprint256.replaceAll(':', '').toLowerCase());
