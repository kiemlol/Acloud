import assert from 'node:assert/strict';
import test from 'node:test';
import { catalog, builtinCommands } from '../builtins.js';
import {
  builtinFile, changeBuiltins, checkBuiltins, identifyBuiltin, loadBuiltins, needsMigration,
} from '../builtin-install.js';

function storage() {
  const files = new Map();
  return {
    files,
    read:async name => files.get(name) ?? null,
    write:async (name,bytes) => files.set(name,bytes.slice()),
    remove:async name => files.delete(name),
    async save(value) { this.metadata = structuredClone(value); },
  };
}

test('all seven files are executable registrations before first boot and survive reload', async () => {
  const io = storage();
  for (const p of catalog) {
    await changeBuiltins(io.metadata ?? {},io,{install:p.id,upgrade:true,bedrock:true});
    const bytes = io.files.get(builtinFile(p));
    assert.ok(WebAssembly.validate(bytes));
    assert.equal(identifyBuiltin(bytes),p);
  }
  assert.equal(io.files.size,7);
  const ids = catalog.map(p=>p.id);
  assert.deepEqual(await loadBuiltins(io.metadata,io),{ features:ids, commands:builtinCommands(ids) });
  assert.deepEqual(await loadBuiltins({},io),{features:[],commands:[]});
  assert.deepEqual(await checkBuiltins(io.metadata,storage()),Object.fromEntries(ids.map(id=>[id,'missing'])));
});

test('shop and economy install together and uninstall keeps player data and external plugins', async () => {
  const io = storage();
  const data = new Uint8Array([1,2]);
  io.files.set('welcome.wasm',data);
  io.files.set('acloud-data.json',data);
  const server = {pluginRuntime:true,mirror:{dirty:false}};
  const value = await changeBuiltins(server,io,{install:'shop'});
  assert.equal(value.mirror.dirty,true);
  assert.deepEqual(value.builtins,['economy','shop']);
  await assert.rejects(changeBuiltins(value,io,{remove:'economy'}),/AcloudEconomy/);
  assert.equal(io.files.size,4);
  const withoutShop = await changeBuiltins(value,io,{remove:'shop'});
  const result = await changeBuiltins(withoutShop,io,{remove:'economy'});
  assert.equal(result.pluginRuntime,true);
  assert.deepEqual([...io.files.keys()],['welcome.wasm','acloud-data.json']);
  assert.equal(io.files.get('acloud-data.json'),data);
});

test('migrate old selections once, reject missing and untrusted files before executing, allow repair', async () => {
  const io = storage();
  const old = {pluginRuntime:true,features:['auth','crossplay']};
  assert.ok(needsMigration(old));
  const value = await changeBuiltins(old,io);
  assert.ok(!needsMigration(value));
  assert.ok(!('features' in value));
  assert.deepEqual(value.builtins,['auth','versions','bedrock']);
  io.files.delete('AcloudAuth.wasm');
  await assert.rejects(loadBuiltins(value,io),/AcloudAuth.wasm/);
  await changeBuiltins(value,io,{install:'auth'});
  assert.deepEqual(await checkBuiltins(value,io),{});
  const foreign = io.files.get('AcloudBedrock.wasm');
  io.files.set('AcloudAuth.wasm',foreign);
  await assert.rejects(loadBuiltins(value,io),/AcloudAuth.wasm/);
  await assert.rejects(changeBuiltins(value,io,{install:'auth'}),/tệp khác/);
  await changeBuiltins(value,io,{remove:'auth'});
  assert.equal(io.files.get('AcloudAuth.wasm'),foreign);
});

test('failed writes and collisions roll back the whole dependency set and preserve unrelated files',async()=>{
  const io = storage(), value = {pluginRuntime:true};
  const foreign = Uint8Array.of(0,97);
  io.files.set('AcloudShop.wasm',foreign);
  await assert.rejects(changeBuiltins(value,io,{install:'shop'}),/tệp khác/);
  assert.deepEqual([...io.files.values()],[foreign]);
  io.files.clear();
  const fail = {...io,save:async()=>{throw Error('full');}};
  await assert.rejects(changeBuiltins(value,fail,{install:'shop'}),/full/);
  assert.equal(io.files.size,0);
  const installed = await changeBuiltins(value,io,{install:'auth'});
  await assert.rejects(changeBuiltins(installed,fail,{remove:'auth'}),/full/);
  assert.deepEqual(await checkBuiltins(installed,io),{});
});

test('upgrade consent, relay availability, known ids and command grants are required before writing',async()=>{
  const io = storage();
  await assert.rejects(changeBuiltins({},io,{install:'auth'}),/xác nhận/);
  const server = {pluginRuntime:true, webPlugins:[{enabled:true,grants:['commands'],commands:['pay']}]};
  await assert.rejects(changeBuiltins(server,io,{install:'bedrock'}),/Bedrock/);
  await assert.rejects(changeBuiltins(server,io,{install:'../x'}),/không hợp lệ/);
  await assert.rejects(changeBuiltins(server,io,{install:'shop'}),/pay/);
  assert.equal(io.files.size,0);
});
