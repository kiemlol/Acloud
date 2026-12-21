// These modules register trusted Rust features and their commands. The server
// metadata is an allowlist, never grant access based on an imported filename.
import { catalog, builtinCommands, selectedFeatures } from './builtins.js';
import { packages } from './builtin-packages.js';

const binaries = new Map(catalog.map(p =>
  [p.id, Uint8Array.from(atob(packages[p.id]), c => c.charCodeAt(0))]));
const matches = (bytes, id) => bytes?.length === binaries.get(id).length &&
  bytes.every((b,i) => b === binaries.get(id)[i]);

export const identifyBuiltin = bytes => catalog.find(p => matches(bytes,p.id));
export const builtinFile = p => p.name + '.wasm';
export const installedIds = value => value.builtins ?? selectedFeatures(value.features);
export const needsMigration = value => !value.builtins && Boolean(value.features?.length);

function lookup(key) {
  const p = catalog.find(p => p.id === key);
  if (!p) throw Error('Plugin không hợp lệ.');
  return p;
}

// The caller holds the server lock across both file and metadata changes.
// Refuse to overwrite unrelated files, including files in imported worlds.
export async function changeBuiltins(value, io, { install, remove, upgrade, bedrock } = {}) {
  if (install !== undefined) lookup(install);
  if (remove !== undefined) lookup(remove);
  const ids = new Set(installedIds(value));
  const add = new Set(needsMigration(value) ? ids : []);
  if (install) {
    if (!value.pluginRuntime && !upgrade) throw Error('Hãy xác nhận chuyển phiên bản máy chủ.');
    if (install === 'bedrock' && !bedrock && !ids.has(install)) throw Error('Relay chưa bật cổng Bedrock.');
    if (install === 'shop') add.add('economy');
    add.add(install);
    for (const key of add) ids.add(key);
  }
  if (remove) {
    if (remove === 'economy' && ids.has('shop')) throw Error('Gỡ AcloudShop trước khi gỡ AcloudEconomy.');
    if (!ids.delete(remove)) throw Error('Danh sách plugin đã thay đổi.');
    add.delete(remove);
  }
  const builtins = [...ids];
  builtinCommands(builtins,value.webPlugins);
  const next = { ...value, builtins, pluginRuntime:Boolean(value.pluginRuntime || builtins.length) };
  delete next.features;
  if (next.mirror) next.mirror = { ...next.mirror, dirty:true };
  const created = [];
  let removed;
  try {
    for (const key of add) {
      const name = builtinFile(lookup(key));
      const old = await io.read(name);
      if (old) {
        if (!matches(old,key)) throw Error('Đã có tệp khác tại plugins/' + name + '. Hãy sao lưu và kiểm tra tệp.');
        continue;
      }
      created.push(name);
      await io.write(name,binaries.get(key));
    }
    if (remove) {
      const name = builtinFile(lookup(remove));
      const old = await io.read(name);
      if (matches(old, remove)) {
        await io.remove(name);
        removed = { name, bytes:old };
      }
    }
    await io.save(next);
    return next;
  } catch (error) {
    if (removed) await io.write(removed.name,removed.bytes);
    for (const name of created) await io.remove(name);
    throw error;
  }
}

export async function checkBuiltins(value, io) {
  const issues = {};
  for (const key of installedIds(value)) {
    const name = builtinFile(lookup(key));
    const bytes = await io.read(name);
    if (!bytes) issues[key] = 'missing';
    else if (!matches(bytes,key)) issues[key] = 'changed';
  }
  return issues;
}

export async function loadBuiltins(value, io) {
  const features = [], commands = [];
  for (const key of installedIds(value)) {
    const p = lookup(key), name = builtinFile(p);
    const bytes = await io.read(name);
    // Imported, modified or missing modules must never silently bypass Auth
    // or gain host callbacks. Only execute exact shipped bytes.
    if (!matches(bytes,key)) throw Error('Kiểm tra plugins/' + name + ' trong mục Plugin trước khi khởi động.');
    const { instance } = await WebAssembly.instantiate(bytes, {
      builtin:{ [key]:() => features.push(key) },
      command:Object.fromEntries(p.commands.map(cmd => [cmd, () => commands.push(cmd)])),
    });
    instance.exports.register();
  }
  builtinCommands(features,value.webPlugins);
  return { features, commands };
}
