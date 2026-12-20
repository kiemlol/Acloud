import { checkOptions, events, fingerprint, maxBytes, maxPlugins } from './plugin-api.js';

function worker() {
  return new Worker(new URL('./plugin-worker.js', import.meta.url), { type:'module' });
}

function load(target, payload) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(Error('Quá thời gian tải plugin.')), 8000);
    target.onerror = () => { clearTimeout(timer); reject(Error('Không thể tạo tiến trình plugin.')); };
    target.onmessage = ({data}) => {
      clearTimeout(timer);
      if (data.error) reject(Error(data.error));
      else resolve(data);
    };
    target.postMessage(payload);
  });
}

export async function inspectPlugin(bytes) {
  if (!bytes.length || bytes.length > maxBytes) throw Error('Tệp .wasm phải có dung lượng từ 1 byte đến 1 MiB.');
  const target = worker();
  try {
    const result = await load(target, { bytes, inspect:true });
    return { ...result, hash:await fingerprint(bytes) };
  } finally { target.terminate(); }
}

// Effects are built by the trusted host. A guest can only send literal
// text with its own prefix to the current sender or to all players.
export function tellraw(id, recipient, text) {
  if (recipient !== '@a' && !/^[a-zA-Z0-9_]{1,16}$/.test(recipient)) return null;
  const literal = ('[' + id + '] ' + text).replace(/[\x00-\x1f\x7f-\x9f§\u2028\u2029]/g, ' ');
  return 'tellraw ' + recipient + ' ' + JSON.stringify({ text:literal });
}

export async function pluginHost(records, read, { budget, send, log, status }) {
  const active = new Set();
  const commands = new Map();
  let players = new Set();
  let started = false;
  let closing = false;
  let remaining = budget;
  async function attach(record) {
    const { id, grants, cpu, ram } = record;
    const bytes = await read(id);
    if (!bytes || await fingerprint(bytes) !== record.hash) throw Error('Tệp đã thay đổi hoặc bị thiếu. Hãy cài lại.');
    const target = worker();
    let initial;
    try {
      initial = await load(target, { bytes, options:record });
      if (initial.manifest.id !== id) throw Error('Sai mã plugin.');
      checkOptions(initial.manifest, record);
      if (ram > remaining) throw Error('Hết ngân sách RAM dành cho plugin.');
      if (grants.includes('commands') && initial.manifest.commands.some(c => commands.has(c))) {
        throw Error('Lệnh đã có plugin khác đăng ký.');
      }
    } catch (error) { target.terminate(); throw error; }
    remaining -= ram;
    let inFlight, timer;
    const queue = [];
    const callers = new Map();
    let commandWindow = performance.now(), requests = 0;
    let since = performance.now(), spent = 0, messages = 0;
    function remove(error) {
      if (!active.delete(entry)) return;
      clearTimeout(timer);
      target.terminate();
      queue.length = 0;
      for (const [key, value] of commands) if (value === entry) commands.delete(key);
      if (error) log(id, error);
      status({ id, state:error ? 'error' : 'stopped', error });
    }
    function pump() {
      if (inFlight || !queue.length || !active.has(entry)) return;
      inFlight = queue.shift();
      // This is a wall-clock watchdog, not a reservation of processor cores.
      timer = setTimeout(() => remove('Quá thời gian phản hồi. Đã dừng plugin.'), Math.max(250,cpu * 4));
      target.postMessage(grants.includes('players') ? inFlight : { ...inFlight, actor:undefined });
    }
    const entry = {
      remove,
      push(kind, value = '', command, actor) {
        if (!active.has(entry)) return;
        // Player traffic cannot fill the queue or disable a healthy plugin.
        if (kind === events.command && actor) {
          const now = performance.now();
          if (now - commandWindow >= 1000) { commandWindow = now; requests = 0; callers.clear(); }
          const count = callers.get(actor) || 0;
          if (count >= 3 || requests >= 10) return;
          callers.set(actor,count + 1);
          requests++;
        }
        if (queue.length >= 32 && kind !== events.stopping) return;
        queue.push({ kind, value, command, actor });
        pump();
      },
      grants,
    };
    target.onerror = () => remove('Tiến trình plugin đã dừng.');
    target.onmessage = ({data}) => {
      if (!active.has(entry) || !inFlight) return;
      clearTimeout(timer);
      if (data.error) return remove(data.error);
      const now = performance.now();
      if (now - since >= 1000) { since = now; spent = messages = 0; }
      spent += data.duration;
      if (spent > cpu) return remove('Vượt giới hạn thời gian xử lý ' + cpu + ' ms/giây.');
      for (const effect of data.output) {
        if (++messages > 10) break;
        const text = effect.text.replace(/[\x00-\x1f\x7f-\x9f§\u2028\u2029]/g,' ');
        const reply = effect.kind === 'reply' && inFlight.kind === events.command && grants.includes('commands');
        if (effect.kind === 'log' || (reply && !inFlight.actor)) log(id, text);
        else if (!closing && (reply || (effect.kind === 'broadcast' && grants.includes('broadcast')))) {
          const line = tellraw(id, reply ? inFlight.actor : '@a', text);
          if (line) send(line);
        }
      }
      status({ id, state:'running', used:data.used, duration:data.duration, spent });
      const stop = inFlight.kind === events.stopping;
      inFlight = null;
      if (stop) remove();
      else pump();
    };
    active.add(entry);
    if (grants.includes('commands')) for (const cmd of initial.manifest.commands) commands.set(cmd, entry);
    status({ id, state:'loaded', used:initial.used });
  }
  // A broken or missing plugin never blocks launching the world.
  for (const record of records.filter(item => item.enabled).slice(0, maxPlugins)) {
    try { await attach(record); }
    catch (error) {
      log(record.id, error.message);
      status({ id:record.id, state:'error', error:error.message });
    }
  }
  return {
    commands:[...commands.keys()],
    event(e) {
      if (closing || !active.size) return;
      if (e.event === 'ready' && !started) {
        started = true;
        for (const entry of active) entry.push(events.ready);
      } else if (e.event === 'stopping') {
        closing = true;
        for (const entry of active) entry.push(events.stopping);
      } else if (!started) return;
      else if (e.event === 'players') {
        const next = new Set(e.names);
        for (const entry of active) if (entry.grants.includes('players')) {
          for (const name of next) if (!players.has(name)) entry.push(events.join,name);
          for (const name of players) if (!next.has(name)) entry.push(events.leave,name);
        }
        players = next;
      } else if (e.event === 'stats') {
        for (const entry of active) if (entry.grants.includes('stats')) {
          entry.push(events.stats, JSON.stringify({ tps:e.tps, online:e.players, max:e.maxPlayers }));
        }
      } else if (e.event === 'saved') {
        for (const entry of active) entry.push(events.saved);
      } else if (e.event === 'plugin-command') {
        const [command, ...args] = e.line.trim().split(/\s+/);
        commands.get(command)?.push(events.command, args.join(' '), command, e.player);
      }
    },
    close() {
      closing = true;
      for (const entry of active) entry.remove();
    },
  };
}
