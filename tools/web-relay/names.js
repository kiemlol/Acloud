// One current DNS reservation per authenticated tunnel identity, including
// offline servers. Only the single relay process writes this file.
import { existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';

const legacy = /^s-[a-f0-9]{20}$/;
const valid = text => typeof text === 'string' && /^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(text);

export function reservations(path, domain) {
  // Leave space for the dot and optional :65535 in the relay's 255-byte field.
  const limit = Math.min(32, 248 - domain.length);
  const records = new Map();
  const owners = new Map();
  if (path && existsSync(path)) {
    for (const [id, base, label] of JSON.parse(readFileSync(path, 'utf8'))) {
      if (!legacy.test(id) || !valid(base) || !valid(label) || legacy.test(label) ||
          label.length > limit || records.has(id) || owners.has(label)) {
        throw new Error('Invalid relay name registry');
      }
      records.set(id, [base, label]);
      owners.set(label, id);
    }
  }

  return (id, requested) => {
    const previous = records.get(id);
    // Older clients can still connect without claiming or releasing names.
    if (!valid(requested) || requested.length > 32) return previous?.[1] ?? id;
    const base = requested.slice(0, limit).replace(/-$/, '');
    if (previous?.[0] === base) return previous[1];
    let label = base;
    for (let n = 2; legacy.test(label) || (owners.has(label) && owners.get(label) !== id); n++) {
      const suffix = String(n);
      label = base.slice(0, limit - suffix.length).replace(/-$/, '') + suffix;
    }
    if (path) {
      const rows = [...records].filter(([owner]) => owner !== id)
        .map(([owner, [name, assigned]]) => [owner, name, assigned]);
      rows.push([id, base, label]);
      writeFileSync(path + '.tmp', JSON.stringify(rows), { mode: 0o600, flush: true });
      renameSync(path + '.tmp', path);
    }
    if (previous) owners.delete(previous[1]);
    records.set(id, [base, label]);
    owners.set(label, id);
    return label;
  };
}
