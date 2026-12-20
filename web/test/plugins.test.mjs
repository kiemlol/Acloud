import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { Worker as Thread } from 'node:worker_threads';
import { setTimeout as delay } from 'node:timers/promises';
import { compilePlugin, checkManifest, checkOptions, fingerprint, maxBytes } from '../plugin-api.js';
import { inspectPlugin, pluginHost, tellraw } from '../plugin-host.js';

// Exercise the same worker as the browser, including termination of runaway code.
globalThis.Worker = class {
  constructor(url) {
    const source = `
      import {parentPort} from 'node:worker_threads';
      globalThis.self = globalThis;
      globalThis.postMessage = m => parentPort.postMessage(m);
      await import(${JSON.stringify(url.href)});
      parentPort.on('message',data=>self.onmessage({data}));
    `;
    this.thread = new Thread(new URL('data:text/javascript,' + encodeURIComponent(source)));
    this.thread.on('message',data=>this.onmessage({data}));
    this.thread.on('error',e=>this.onerror(e));
  }
  postMessage(m) { this.thread.postMessage(m); }
  terminate() { this.thread.terminate(); }
};
const welcome = await readFile(new URL('../welcome.wasm',import.meta.url));
const inspected = await inspectPlugin(welcome);
const record = { ...inspected.manifest, hash:inspected.hash, enabled:true, ram:2, cpu:25, grants:['commands'] };
async function until(check) {
  for (let i=0;i<250;i++) {
    if (check()) return;
    await delay(10);
  }
  assert.fail('Timed out waiting for worker response');
}
async function fixture(t, entries) {
  const lines = [], logs = [], statuses = [];
  const host = await pluginHost(entries.map(([item])=>item), async id=>entries.find(([p])=>p.id===id)[1], {
    budget:128, log:(id,text)=>logs.push([id,text]), send:line=>lines.push(line),status:e=>statuses.push(e),
  });
  t.after(()=>host.close());
  return { host, lines, logs, statuses };
}
test('manifest, size, import namespace, permissions and execution options are enforced',async()=>{
  assert.equal(inspected.minimum,1);
  assert.equal(inspected.hash,await fingerprint(welcome));
  for (const change of [{id:'../abc'},{commands:['stop;']},{commands:['a','a']},{abi:2},{permissions:['op']},{permissions:[]}]) {
    assert.throws(()=>checkManifest({...record,...change}));
  }
  for (const change of [{ram:500},{cpu:0},{grants:['stats']}]) assert.throws(()=>checkOptions(record,{...record,...change}));
  for (const bytes of [Buffer.alloc(maxBytes+1),welcome.subarray(0,32), Buffer.from(welcome.toString('latin1').replace('acloud','wasi__'),'latin1')]) {
    await assert.rejects(()=>compilePlugin(bytes));
  }
  assert.equal(tellraw('abc','@e','x'),null);
  const text = 'hi"}\nstop\r§';
  const line = tellraw('abc','Alex',text);
  assert.equal(JSON.parse(line.slice('tellraw Alex '.length)).text,'[abc] hi"} stop  ');
});
test('commands can only reply to their sender, and join events require grants',async t=>{
  const {host,lines,logs,statuses} = await fixture(t,[[record,welcome]]);
  assert.deepEqual(host.commands,['hello']);
  host.event({event:'ready'});
  host.event({event:'players',names:['Alex']});
  host.event({event:'plugin-command',line:'hello',player:'Alex'});
  host.event({event:'plugin-command',line:'hello world',player:null});
  await until(()=>statuses.filter(e=>e.state==='running').length===3);
  host.event({event:'stopping'});
  await until(()=>statuses.at(-1)?.state==='stopped');
  assert.deepEqual(lines,['tellraw Alex {"text":"[welcome] Xin chào! Welcome"}']);
  assert.deepEqual(logs,[['welcome','Welcome 1.0.0'],['welcome','Xin chào! Welcome']]);
});
test('optional broadcasts, name changes and disabled command permission',async t=>{
  const {host,lines,statuses} = await fixture(t,[[{...record,grants:['players','broadcast']},welcome]]);
  assert.deepEqual(host.commands,[]);
  host.event({event:'ready'});
  for (const names of [['Alex'],['Alex'],['Steve']]) host.event({event:'players',names});
  await until(()=>statuses.filter(e=>e.state==='running').length===4);
  host.event({event:'stopping'});
  await until(()=>statuses.at(-1)?.state==='stopped');
  assert.deepEqual(lines,['Alex','Steve'].map(n=>'tellraw @a {"text":"[welcome] Chào mừng '+n+'"}'));
});
test('disabled or modified binaries never register',async t=>{
  const {host,statuses} = await fixture(t,[[record,welcome.subarray(0,30)],[{...record,enabled:false},welcome]]);
  assert.deepEqual(host.commands,[]);
  assert.deepEqual(statuses.map(s=>s.state),['error']);
});

// Minimal module importing a memory and exporting on_event(i32,i32).
function guest(id, body, extra = []) {
  const section = (tag,bytes)=>[tag,bytes.length,...bytes];
  const name = value=>[value.length,...Buffer.from(value)];
  const manifest = JSON.stringify({abi:1,id,name:id,version:'1'});
  return Uint8Array.from([0,97,115,109,1,0,0,0,
    ...section(1,[1,96,2,127,127,0]),
    ...section(2,[1,...name('acloud'),...name('memory'),2,0,1]),
    ...section(3,[1,0]),...extra,
    ...section(7,[1,...name('on_event'),0,0]),
    ...section(10,[1,body.length+2,0,...body,11]),
    ...section(0,[...name('acloud'),...Buffer.from(manifest)])]);
}
test('a loop, memory growth beyond cap and traps are isolated from healthy guests',async t=>{
  await assert.rejects(()=>compilePlugin(guest('extra',[],[5,3,1,0,1])));
  const guests = [
    guest('forever',[3,64,12,0,11]), // loop br 0 end
    guest('trapped',[0]), // unreachable
    guest('bounded',[65,31,64,0,26,65,1,64,0,65,127,71,4,64,0,11]), // grow to 32 pages, require -1 on one more
  ];
  const entries = [[record,welcome]];
  for (const bytes of guests) {
    const {manifest,hash} = await inspectPlugin(bytes);
    entries.push([{...manifest,hash,ram:2,cpu:25,enabled:true,grants:[]},bytes]);
  }
  const {host,logs,statuses} = await fixture(t,entries);
  host.event({event:'ready'});
  await until(()=>statuses.some(s=>s.id==='forever' && s.state==='error'));
  host.event({event:'plugin-command',line:'hello'});
  await until(()=>logs.length===4);
  assert.match(logs.at(-1)[1],/Xin chào/);
  assert.ok(statuses.some(s=>s.id==='bounded' && s.state==='running' && s.used===2097152));
  assert.ok(statuses.some(s=>s.id==='trapped' && s.state==='error'));
});
