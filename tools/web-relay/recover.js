// Only called by the root-only local recovery script on the dedicated VPS.
import { readFileSync } from 'node:fs';
import { openAccounts, resetPassword } from './accounts.js';

const db = openAccounts('/var/lib/acloud-relay/accounts.sqlite');
try {
  await resetPassword(db, process.argv[2], readFileSync(0, 'utf8'));
  console.log('Password changed. Sign in again on the panel.');
} finally {
  db.close();
}
