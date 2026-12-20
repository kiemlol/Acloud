// Starts the server: the shared memory, the kernel worker and one worker per thread of the
// module. Used by the runtime (`runtime.js`) and by the tests under Node, which bring their own
// way to start workers.

import { onMessage } from './wasi.js';

// Thrown by `memoryImport` when `bytes` end before its import section does.
const INCOMPLETE = new Error('the module ends before its import section');

// The limits of the memory the module imports (`env.memory`), read from its import section
// (`bytes` may be only the module's start).
export function memoryImport(bytes) {
  let at = 8;
  const leb = () => {
    let result = 0;
    let shift = 0;
    for (;;) {
      if (at >= bytes.length) throw INCOMPLETE;
      const byte = bytes[at++];
      result += (byte & 0x7f) * 2 ** shift;
      if (!(byte & 0x80)) return result;
      shift += 7;
    }
  };
  const name = () => {
    const len = leb();
    const value = new TextDecoder().decode(bytes.subarray(at, at + len));
    at += len;
    return value;
  };
  const limits = () => {
    const flags = bytes[at++];
    const initial = leb();
    const maximum = flags & 1 ? leb() : undefined;
    return { initial, maximum, shared: (flags & 2) !== 0 };
  };
  for (;;) {
    if (at >= bytes.length) throw INCOMPLETE;
    const id = bytes[at++];
    const size = leb();
    const end = at + size;
    if (id !== 2) {
      at = end;
      continue;
    }
    if (end > bytes.length) throw INCOMPLETE;
    for (let count = leb(); count > 0; count--) {
      const module = name();
      const field = name();
      const kind = bytes[at++];
      if (kind === 0) leb();
      else if (kind === 1) {
        at++;
        limits();
      } else if (kind === 2) {
        const memory = limits();
        if (module === 'env' && field === 'memory') return memory;
      } else if (kind === 3) at += 2;
      else if (kind === 4) {
        at++;
        leb();
      }
    }
    break;
  }
  throw new Error('the module imports no memory');
}

// Consume the response once. Cloning a large body for the import header
// leaves a second stream that some mobile browsers buffer or stall on.
export async function loadModule(url, { progress = () => {}, idleMs = 25000, compileMs = 60000 } = {}) {
  for (let attempt = 0; ; attempt++) {
    const controller = new AbortController();
    let timer, reader, timedOut;
    const alarm = (ms, message) => {
      clearTimeout(timer);
      timer = setTimeout(() => {
        timedOut = Error(message);
        controller.abort();
        reader?.cancel().catch(() => {});
      }, ms);
    };
    const network = () => alarm(idleMs, 'Tải máy chủ bị gián đoạn. Kiểm tra mạng rồi thử lại.');
    let compiling = false;
    try {
      progress({ stage:'download', bytes:0, attempt });
      network();
      const response = await fetch(url, { signal:controller.signal, cache:attempt ? 'reload' : 'default' });
      if (response.status === 401 || (response.redirected && new URL(response.url).pathname === '/login.html')) {
        throw Error('Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.');
      }
      if (!response.ok) throw Error('Tải máy chủ thất bại (HTTP ' + response.status + ').');
      if (!response.body || !response.headers.get('content-type')?.startsWith('application/wasm')) {
        throw Error('Máy chủ không trả về tệp WASM. Hãy tải lại trang.');
      }
      reader = response.body.getReader();
      let header = new Uint8Array(0), limits, bytes = 0, last = 0;
      const stream = new ReadableStream({
        async pull(sink) {
          const chunk = await reader.read();
          if (timedOut) throw timedOut;
          if (chunk.done) {
            if (!limits) throw Error('Tệp WASM thiếu phần khai báo bộ nhớ.');
            compiling = true;
            progress({ stage:'compile', bytes });
            alarm(compileMs, 'Biên dịch WASM quá lâu. Hãy đóng các tab không dùng rồi thử lại.');
            sink.close();
            return;
          }
          const data = chunk.value;
          bytes += data.length;
          network();
          if (!limits) {
            const grown = new Uint8Array(header.length + data.length);
            grown.set(header);
            grown.set(data, header.length);
            header = grown;
            try { limits = memoryImport(header); header = null; }
            catch (error) { if (error !== INCOMPLETE || header.length > 1048576) throw error; }
          }
          if (bytes - last >= 524288) {
            progress({ stage:'download', bytes, attempt });
            last = bytes;
          }
          sink.enqueue(data);
        },
        cancel() { return reader.cancel(); },
      });
      const input = new Response(stream, { headers:{ 'Content-Type':'application/wasm' } });
      const compiled = WebAssembly.compileStreaming(input);
      const timeout = new Promise((_, reject) => {
        controller.signal.addEventListener('abort', () => reject(timedOut), { once:true });
      });
      const module = await Promise.race([compiled, timeout]);
      return { module, limits };
    } catch (error) {
      if (compiling || (!timedOut && !(error instanceof TypeError))) throw timedOut || error;
      if (attempt) throw timedOut || Error('Không tải được WASM. Hãy kiểm tra mạng và thử lại.');
    } finally {
      clearTimeout(timer);
      reader?.cancel().catch(() => {});
    }
  }
}

// The memory one core's threads may take (their 16 MiB stacks and work) in the shared memory.
const MEMORY_PER_CORE = 128 << 20;

// The cores the server may count on (`SOULSHALE_CORES`; WASI tells it none): the machine's
// (`navigator.hardwareConcurrency`, under Node `os.availableParallelism()`), at most one per
// `MEMORY_PER_CORE` of the memory's `maximum` pages, so the server's worker pools fit in it.
export function hostCores(maximum) {
  const machine = Math.floor(Number(globalThis.navigator?.hardwareConcurrency));
  const cores = Number.isFinite(machine) && machine >= 1 ? machine : 1;
  return Math.max(1, Math.min(cores, Math.floor((maximum * 65536) / MEMORY_PER_CORE)));
}

// Starts the server: the module in `bytes`, or compiled (`module` with its `limits` from
// `loadModule`). `maximum` caps the memory (pages, at most the module's own maximum).
// `spawn(kind)` starts `kernel.js` or `thread.js` as a worker, `channel()` makes a pair of
// message ports. `storage` is the backend of the root folder, `mounts` ([{ at, storage }])
// more backends under folders of it. `args` follow the program name (`['settings', 'get']`
// runs the settings mode instead of the server). Calls `onOutput(text, stream)` with the
// console output, `onEvent(object)` with each status event (`{event: 'ready'}`, …, see
// `src/events.rs`) and `onExit(code, error)` once when it ended.
export async function startServer({ bytes, module, limits, maximum, spawn, channel, storage, mounts, env, args = [], gateway, preferredGateway, apiRelay, startupMs = 30000, onOutput, onEvent = () => {}, onExit }) {
  if (!module) {
    module = await WebAssembly.compile(bytes);
    limits = memoryImport(bytes);
  }
  const ceiling = limits.maximum ?? 16384;
  maximum = Math.max(limits.initial, Math.min(maximum ?? ceiling, ceiling));
  const memory = new WebAssembly.Memory({ initial: limits.initial, maximum, shared: true });
  // Threads std starts without a size (`thread::scope`) get 1 MiB on WASI, and WebAssembly has
  // no guard page below a stack: an overflow silently overwrites the heap. They get the size
  // of the server's own threads (`soulshale_platform::thread::STACK`).
  env = { RUST_MIN_STACK: String(16 << 20), SOULSHALE_CORES: String(hostCores(maximum)), ...env };
  const ids = new SharedArrayBuffer(4);
  const workers = new Set();
  let ended = false;
  // The answers of the kernel's file calls (`files`), by request id.
  const pending = new Map();
  let requests = 0;

  const kernel = spawn('kernel');
  workers.add(kernel);
  let initialized = false, initTimer, firstActivity;
  function watch(worker, failed) {
    for (const event of ['error', 'messageerror']) {
      if (worker.addEventListener) worker.addEventListener(event, failed);
      else worker.on?.(event, failed);
    }
  }
  await new Promise((ready, failed) => {
    initTimer = setTimeout(() => failed(Error('Không mở được bộ nhớ trình duyệt trong thời gian chờ. Hãy thử lại.')), startupMs);
    onMessage(kernel, (message) => {
      if (message.initError) failed(Error('Không mở được thư mục máy chủ. ' + message.initError));
      else if (message.ready) { initialized = true; ready(); }
      else if (message.out !== undefined) onOutput(message.out, message.stream);
      else if (message.event !== undefined) onEvent(JSON.parse(message.event));
      else if (message.answer) {
        const { id, result, error } = message.answer;
        const call = pending.get(id);
        pending.delete(id);
        if (call) error === undefined ? call.resolve(result) : call.reject(Object.assign(new Error(error.message), error));
      }
    });
    watch(kernel, error => {
      const detail = error?.message || 'Trình duyệt không khởi tạo được bộ xử lý tệp.';
      if (initialized) end(134, detail);
      else failed(Error(detail));
    });
    kernel.postMessage({ init: { memory, storage, mounts: mounts ?? [], gateway, preferredGateway, apiRelay } });
  }).catch(error => {
    kernel.terminate();
    throw error;
  }).finally(() => clearTimeout(initTimer));

  function end(code, error) {
    clearTimeout(firstActivity);
    if (ended) return;
    ended = true;
    for (const worker of workers) worker.terminate();
    workers.clear();
    for (const call of pending.values()) call.reject(new Error('the server ended'));
    pending.clear();
    onExit(code, error);
  }

  function startThread(tid, arg) {
    const [kernelSide, threadSide] = channel();
    kernel.postMessage({ thread: kernelSide }, [kernelSide]);
    const worker = spawn('thread');
    workers.add(worker);
    onMessage(worker, (message) => {
      if (tid === 0) clearTimeout(firstActivity);
      if (message.spawn) {
        try { startThread(message.spawn.tid, message.spawn.arg); }
        catch (error) { end(134, error.message); }
      } else if (message.exit !== undefined) end(message.exit, message.error);
      else if (message.done !== undefined) {
        workers.delete(worker);
        worker.terminate();
      }
    });
    const failed = (error) => end(134, String(error && (error.stack || error.message) ? error.stack || error.message : error));
    watch(worker, failed);
    worker.postMessage(
      { module, memory, kernel: threadSide, tid, arg, argv: ['soulshale-web', ...args], env, ids },
      [threadSide],
    );
  }

  // The main thread acknowledges instantiation before Rust opens the world.
  firstActivity = setTimeout(() => end(134, 'Luồng WASM không phản hồi. Hãy thử giảm RAM hoặc số luồng CPU.'), startupMs);
  try { startThread(0, 0); }
  catch (error) {
    clearTimeout(firstActivity);
    for (const worker of workers) worker.terminate();
    throw error;
  }
  return {
    // Sends a console line.
    send: (line) => kernel.postMessage({ stdin: `${line}\n` }),
    // Stops the server like `/stop`.
    stop: () => kernel.postMessage({ stdin: 'stop\n' }),
    // Ends every worker at once (the world is not saved).
    kill: () => end(137, 'killed'),
    // Reads the server's files through the kernel, which holds them open while it runs:
    // `files('list', path)` the entries of a folder ([{ name, type }]), `files('stat', path)`
    // ({ type, size, mtimeMs } or null), `files('read', path, at, length)` bytes.
    files: (op, ...args) => {
      if (ended) return Promise.reject(new Error('the server ended'));
      const id = ++requests;
      return new Promise((resolve, reject) => {
        pending.set(id, { resolve, reject });
        kernel.postMessage({ files: { id, op, args } });
      });
    },
  };
}
