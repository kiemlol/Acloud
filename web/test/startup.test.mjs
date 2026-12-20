import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { loadModule, startServer } from '../host.js';

// Valid tiny WASM module importing env.memory with a one-page minimum.
const bytes = Uint8Array.of(0,97,115,109,1,0,0,0,2,15,1,3,101,110,118,6,109,101,109,111,114,121,2,0,1);
function response(body) {
  return new Response(body, { headers:{'Content-Type':'application/wasm'} });
}

test('one-pass loader accepts a split import section without cloning the response',async t=>{
  const progress = [];
  const res = response(new ReadableStream({start(sink) {
    for (const byte of bytes) sink.enqueue(Uint8Array.of(byte));
    sink.close();
  }}));
  res.clone = () => assert.fail('unexpected second stream');
  t.mock.method(globalThis,'fetch',async()=>res);
  const result = await loadModule('/acloud-web.wasm',{progress:e=>progress.push(e)});
  assert.equal(result.limits.initial,1);
  assert.ok(result.module instanceof WebAssembly.Module);
  assert.equal(progress.at(-1).stage,'compile');
  assert.equal(progress.at(-1).bytes,bytes.length);
});

test('a stalled response is cancelled and retried once without using the cached response',async t=>{
  const requests = [];
  let cancelled = 0;
  t.mock.method(globalThis,'fetch',async (url, options)=>{
    requests.push(options.cache);
    return requests.length === 1 ? response(new ReadableStream({
      start(sink) { sink.enqueue(bytes.slice(0,8)); },
      cancel() { cancelled++; },
    })) : response(bytes);
  });
  assert.equal((await loadModule('/acloud-web.wasm',{idleMs:40})).limits.initial,1);
  assert.deepEqual(requests,['default','reload']);
  assert.equal(cancelled,1);
});

test('unresponsive downloads stop retrying and an expired session skips compilation',async t=>{
  const fetch = t.mock.method(globalThis,'fetch',async (url,{signal})=>new Promise((_,reject)=>{
    signal.addEventListener('abort',()=>reject(signal.reason));
  }));
  await assert.rejects(loadModule('/core',{idleMs:20}),/gián đoạn/);
  assert.equal(fetch.mock.callCount(),2);
  fetch.mock.mockImplementation(async()=>new Response('',{status:401}));
  await assert.rejects(loadModule('/core'),/đăng nhập/);
  assert.equal(fetch.mock.callCount(),3);
});

function fakeHost(init) {
  const workers = [];
  const options = {
    startupMs:25, module:{}, limits:{initial:1,maximum:2},
    channel:()=>[{},{}],
    spawn(kind) {
      const worker = new EventEmitter();
      worker.postMessage = m => { if (m.init && init) worker.emit('message',init); };
      worker.terminate = () => { worker.terminated = true; };
      workers.push(worker);
      return worker;
    },
  };
  return {options,workers};
}
test('storage worker failure or silence releases the worker and rejects startup', async()=>{
  for (const init of [{initError:'no storage'},null]) {
    const {options,workers} = fakeHost(init);
    await assert.rejects(startServer(options), init ? /no storage/ : /thời gian chờ/);
    assert.equal(workers.length,1);
    assert.equal(workers[0].terminated,true);
  }
});
test('a stalled main thread releases all workers and reports its startup failure', async()=>{
  const {options,workers} = fakeHost({ready:true});
  const exited = Promise.withResolvers();
  await startServer({...options,onExit:(code,reason)=>exited.resolve({code,reason})});
  const result = await exited.promise;
  assert.equal(result.code,134);
  assert.match(result.reason,/WASM/);
  assert.equal(workers.length,2);
  assert.ok(workers.every(w=>w.terminated));
});
