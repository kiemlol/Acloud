// Acloud browser plugin ABI v1. Guests import only explicit functions and a
// host-owned, non-shared memory. No WASI, JavaScript, OPFS, DOM or raw console.
export const permissions = Object.freeze({
  commands: 'Nhận lệnh /ac đã đăng ký và trả lời người gửi',
  players: 'Đọc tên người chơi khi vào, rời và gửi lệnh',
  stats: 'Nhận TPS và số người chơi',
  broadcast: 'Gửi thông báo cho tất cả người chơi',
});
export const ramOptions = [2, 4, 8, 16, 32, 64];
export const cpuOptions = [10, 25, 50, 100];
export const maxBytes = 1024 * 1024;
export const maxPlugins = 8;
export const events = Object.freeze({ ready:1, command:2, join:3, leave:4, stats:5, saved:6, stopping:7 });
const invalid = () => { throw Error('Plugin không đúng chuẩn Acloud WASM v1.'); };

export function checkManifest(m) {
  if (!m || m.abi !== 1 || typeof m.id !== 'string' || !/^[a-z][a-z0-9_-]{1,31}$/.test(m.id) ||
      typeof m.name !== 'string' || !m.name.trim() || m.name.length > 48 || /[\x00-\x1f]/.test(m.name) ||
      typeof m.version !== 'string' || !/^[0-9][0-9a-zA-Z.+-]{0,23}$/.test(m.version)) invalid();
  const { commands = [], permissions: grants = [] } = m;
  if (!Array.isArray(commands) || commands.length > 8 || new Set(commands).size !== commands.length ||
      !commands.every(n => typeof n === 'string' && /^[a-z][a-z0-9_]{0,23}$/.test(n)) ||
      !Array.isArray(grants) || new Set(grants).size !== grants.length ||
      !grants.every(g => typeof g === 'string' && Object.hasOwn(permissions,g)) ||
      Boolean(commands.length) !== grants.includes('commands')) invalid();
  return { abi:1, id:m.id, name:m.name.trim(), version:m.version, commands, permissions:grants };
}

// The engine validates the full binary. Check structural limits before
// compiling, including internal memories, GC types and unbounded tables.
function limits(bytes) {
  if (!(bytes instanceof Uint8Array) || bytes.length < 8 || bytes.length > maxBytes) invalid();
  let pos = 8;
  const u32 = () => {
    let n = 0;
    for (let shift = 0; shift <= 28 && pos < bytes.length; shift += 7) {
      const b = bytes[pos++];
      n += (b & 127) * 2 ** shift;
      if (!(b & 128)) return n;
    }
    invalid();
  };
  const skipString = () => { const length = u32(); pos += length; };
  let memory;
  const types = [], functions = [];
  let onEvent = false;
  while (pos < bytes.length) {
    const section = bytes[pos++];
    const size = u32();
    const end = pos + size;
    if (end > bytes.length || section === 5 || section === 8) invalid();
    if (section === 1) {
      const count = u32();
      if (count > 4096) invalid();
      for (let i = 0; i < count; i++) {
        if (bytes[pos++] !== 0x60) invalid();
        const signature = [];
        for (let j = 0; j < 2; j++) {
          const length = u32();
          if (length > 128) invalid();
          signature.push(bytes.subarray(pos,pos + length).join(','));
          for (let k = 0; k < length; k++) if (![127,126,125,124,123].includes(bytes[pos++])) invalid();
        }
        types.push(signature.join('/'));
      }
    }
    if (section === 2) {
      const count = u32();
      if (count > 12) invalid();
      for (let i = 0; i < count; i++) {
        skipString(); skipString();
        const kind = bytes[pos++];
        if (kind === 0) {
          const type = types[u32()];
          if (type !== '127,127/127') invalid();
          functions.push(type);
          continue;
        }
        if (kind !== 2 || memory) invalid();
        const flags = u32();
        if (flags > 1) invalid();
        memory = { initial:u32(), maximum:flags ? u32() : 1024 };
      }
    }
    if (section === 3) {
      const count = u32();
      if (count > 8192) invalid();
      for (let i = 0; i < count; i++) functions.push(types[u32()]);
    }
    if (section === 7) {
      const count = u32();
      if (count > 128) invalid();
      for (let i = 0; i < count; i++) {
        const length = u32();
        const name = bytes.subarray(pos,pos + length);
        pos += length;
        const kind = bytes[pos++], index = u32();
        if (kind === 0 && length === 8 && new TextDecoder().decode(name) === 'on_event') {
          onEvent = functions[index] === '127,127/';
        }
      }
    }
    if (section === 4) {
      if (u32() !== 1 || bytes[pos++] !== 0x70 || u32() !== 1 || u32() > 4096 || u32() > 4096) invalid();
    }
    if (pos > end) invalid();
    pos = end;
  }
  if (!onEvent || !memory || memory.initial > 1024) invalid();
  return memory;
}

export async function compilePlugin(bytes) {
  const memory = limits(bytes);
  const module = await WebAssembly.compile(bytes);
  const sections = WebAssembly.Module.customSections(module, 'acloud');
  if (sections.length !== 1 || sections[0].byteLength > 4096) invalid();
  const manifest = checkManifest(JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(sections[0])));
  for (const {module:ns, name, kind} of WebAssembly.Module.imports(module)) {
    if (ns !== 'acloud') invalid();
    if (name === 'memory' && kind === 'memory') continue;
    if (kind !== 'function' || !['read','actor','command','log','reply','broadcast'].includes(name)) invalid();
    if (name === 'broadcast' && !manifest.permissions.includes('broadcast')) invalid();
    if (name === 'actor' && !manifest.permissions.includes('players')) invalid();
    if (['command','reply'].includes(name) && !manifest.permissions.includes('commands')) invalid();
  }
  return { module, manifest, memory };
}

export async function fingerprint(bytes) {
  const hash = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(hash), b => b.toString(16).padStart(2,'0')).join('');
}

export function checkOptions(m, {ram, cpu, grants}) {
  if (!ramOptions.includes(ram) || !cpuOptions.includes(cpu) || !Array.isArray(grants) ||
      !grants.every(g => m.permissions.includes(g))) invalid();
}
