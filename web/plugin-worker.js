// Only this dedicated worker instantiates guest code. Return effects in a
// bounded batch, never raw commands, and discard the whole batch on a trap.
import { compilePlugin, checkOptions, events } from './plugin-api.js';

let run, memory, message, output;
const encoder = new TextEncoder();
const decoder = new TextDecoder('utf-8', { fatal:true });

function copy(text, pointer, capacity) {
  const bytes = encoder.encode(text);
  if (bytes.length > (capacity >>> 0)) return -1;
  new Uint8Array(memory.buffer, pointer >>> 0, bytes.length).set(bytes);
  return bytes.length;
}
function emit(kind, pointer, length) {
  if (!Number.isInteger(length) || length < 1 || length > 512 || output.length >= 4) return 0;
  const text = decoder.decode(new Uint8Array(memory.buffer, pointer >>> 0, length));
  output.push({ kind, text });
  return 1;
}

self.onmessage = async ({ data }) => {
  try {
    if (data.bytes) {
      const { module, manifest, memory:limits } = await compilePlugin(data.bytes);
      const minimum = Math.ceil(limits.initial / 16);
      if (data.inspect) return postMessage({ manifest, minimum });
      checkOptions(manifest, data.options);
      const { ram, grants } = data.options;
      if (minimum > ram) throw Error('Không đủ bộ nhớ cho plugin.');
      memory = new WebAssembly.Memory({ initial:limits.initial, maximum:Math.min(limits.maximum, ram * 16) });
      const instance = await WebAssembly.instantiate(module, { acloud: {
        memory,
        read:(p,n) => copy(message.value,p,n),
        command:(p,n) => copy(message.command || '',p,n),
        actor:(p,n) => copy(grants.includes('players') ? message.actor || '' : '',p,n),
        log:(p,n) => emit('log',p,n),
        reply:(p,n) => message.kind === events.command && grants.includes('commands') ? emit('reply',p,n) : 0,
        broadcast:(p,n) => grants.includes('broadcast') ? emit('broadcast',p,n) : 0,
      } });
      run = instance.exports.on_event;
      postMessage({ ready:true, manifest, used:memory.buffer.byteLength });
      return;
    }
    message = data;
    output = [];
    const before = performance.now();
    run(message.kind, encoder.encode(message.value).length);
    postMessage({ output, duration:performance.now() - before, used:memory.buffer.byteLength });
  } catch (error) {
    postMessage({ error:error instanceof WebAssembly.RuntimeError ? 'Plugin gặp lỗi khi thực thi.' :
      error instanceof WebAssembly.CompileError || error instanceof SyntaxError ? 'Tệp WASM không hợp lệ.' :
      String(error.message).slice(0,160) });
  }
};
