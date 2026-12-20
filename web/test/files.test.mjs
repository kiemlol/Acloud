// Run with node --test web/test/files.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { files, init } from '../runtime.js';

function directory(children) {
  const handles = Object.fromEntries(Object.entries(children).map(([name, value]) =>
    [name, typeof value === 'string' ? { kind:'file', getFile:async () => new File([value], name) } : directory(value)]));
  function get(name, type) {
    const item = handles[name];
    if (item?.kind !== type) throw new DOMException('missing', item ? 'TypeMismatchError' : 'NotFoundError');
    return item;
  }
  return {
    kind:'directory', entries:() => Object.entries(handles),
    getFileHandle:name => get(name,'file'), getDirectoryHandle:name => get(name,'directory'),
  };
}

test('file browser uses the selected account and current imported folder, with safe previews', async () => {
  const servers = {
    'abc.json':JSON.stringify({ id:'abc', folder:'abc~1' }),
    abc:{ 'old.txt':'old' },
    'abc~1':{
      world:{ 'level.dat':'binary' }, 'server.properties':'motd=Smile',
      'tunnel.key':'private', 'large.log':'a'.repeat(200000), cache:{}, tmp:{},
    },
  };
  const root = directory({soulshale:{accounts:{alice:{servers},bob:{servers:{}}}}});
  Object.defineProperties(navigator, {
    storage:{value:{getDirectory:async () => root}, configurable:true},
    locks:{value:{query:async () => ({held:[]})}, configurable:true},
  });
  init({account:'alice'});
  assert.deepEqual((await files.list('abc',[])).map(e=>e.name), ['world','server.properties','tunnel.key','large.log']);
  assert.deepEqual(await files.sizes('abc',[],['server.properties','missing']),[10,undefined]);
  const locked = await files.inspect('abc',['tunnel.key']);
  assert.equal(locked.protected,true);
  assert.equal(locked.file,undefined);
  assert.equal(locked.text,undefined);
  assert.equal((await files.inspect('abc',['world','level.dat'])).text,undefined);
  const log = await files.inspect('abc',['large.log']);
  assert.equal(log.text.length,128 * 1024);
  assert.equal(log.file.size,200000);
  assert.equal(log.truncated,true);
  for (const name of ['..','.','cache','tmp','/','foo/bar','foo\\bar','']) {
    await assert.rejects(files.list('abc',[name]),{code:'path'});
  }
  init({account:'bob'});
  await assert.rejects(files.list('abc',[]),{code:'missing'});
});
