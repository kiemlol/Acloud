// Acloud dashboard. Server files stay in the runtime's account-specific OPFS
// directory. Only UI preferences are kept in localStorage.
import { pluginPanel } from './plugin-panel.js';
import { fileBrowser } from './file-view.js';
import * as rt from './runtime.js';
import { landscape } from './scene.js';

const $ = id => document.getElementById(id);
const all = selector => [...document.querySelectorAll(selector)];
const icons = {
  home:'M3 10l9-7 9 7v11h-7v-7h-4v7H3z',
  coins:'M15 7a6 4 0 1 1-12 0 6 4 0 1 1 12 0M3 7v5a6 4 0 0 0 5 4M15 7v3M21 14a6 4 0 1 1-12 0 6 4 0 1 1 12 0M9 14v4a6 4 0 1 0 12 0v-4',
  shield:'M12 2l8 3v6c0 5-4 9-8 11-4-2-8-6-8-11V5zM9 12l2 2 4-5',
  shop:'M3 4h18l1 6a3.4 3.4 0 0 1-6.7 0 3.4 3.4 0 0 1-6.6 0A3.4 3.4 0 0 1 2 10zM4 14v7h16v-7M10 21v-5h4v5',
  plug:'M8 3v6m8-6v6M5 9h14v3a7 7 0 0 1-14 0zM12 19v3',
  search:'M19 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0m-2 6 5 5',
  document:'M14 2H5v20h14V7zM14 2v6h5M9 12h6M9 16h6',
  grid:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  terminal:'M3 4h18v16H3zM7 9l3 3-3 3m6 0h4',
  users:'M15 21v-2a5 5 0 0 0-5-5H7a5 5 0 0 0-5 5v2M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8M16 4a4 4 0 0 1 0 7m2 4q4 1 4 6',
  pulse:'M2 12h5l3-9 4 18 3-9h5',
  sliders:'M3 6h4m4 0h10M3 12h11m4 0h3M3 18h4m4 0h10M7 4h4v4H7zM14 10h4v4h-4zM7 16h4v4H7z',
  archive:'M2 4h20v5H2zM4 9v11h16V9M10 13h4',
  help:'M22 12a10 10 0 1 0-20 0 10 10 0 0 0 20 0M9 9a3 3 0 1 1 5 2c-1 1-2 1-2 3m0 3h.01',
  server:'M3 3h18v7H3zM3 14h18v7H3zM6.5 6.5h.4m-.4 11h.4',
  plus:'M12 4v16M4 12h16',down:'M6 9l6 6 6-6',right:'M9 6l6 6-6 6',menu:'M3 6h18M3 12h18M3 18h18',
  edit:'M4 16 16 4a2.8 2.8 0 0 1 4 4L8 20l-5 1zM14 6l4 4',
  play:'M6 4v16l14-8Z',stop:'M5 5h14v14H5z',restart:'M4 4v6h6M4 10a8.5 8.5 0 1 1 .5 6',
  gear:'M9 4l1-2h4l1 2 3 2 2 .1 2 4-2 2v2l2 1-2 4h-3l-2 1-1 2h-4l-1-2-2-1H4l-2-4 2-2v-2l-2-1 2-4h2zM15.5 12a3.5 3.5 0 1 0-7 0 3.5 3.5 0 1 0 7 0',
  globe:'M22 12a10 10 0 1 0-20 0 10 10 0 0 0 20 0M2 12h20M12 2q-9 10 0 20 9-10 0-20',
  copy:'M9 9h12v12H9zM15 5V3H3v12h2',clock:'M22 12a10 10 0 1 0-20 0 10 10 0 0 0 20 0M12 6v6l4 2',
  ram:'M2 6h20v10H2zM6 10v2m4-2v2m4-2v2m4-2v2M5 16v3m4-3v3m6-3v3m4-3v3',
  disk:'M5 4h14l3 10v6H2v-6L5 4ZM2 14h20M6 17h.2M10 17h.2',
  cpu:'M5 5h14v14H5zM9 9h6v6H9zM9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3',
  trash:'M3 6h18M6 6l1 15h10l1-15M9 6V3h6v3m-5 4v7m4-7v7',expand:'M3 9V3h6m6 0h6v6M3 15v6h6m6 0h6v-6',
  send:'M2 10l20-8-8 20-3-9zM11 13 22 2',save:'M4 3h13l4 4v14H3V3zM8 3v6h8V3M8 21v-7h8v7',
  download:'M12 3v12m-5-5 5 5 5-5M3 16v5h18v-5',upload:'M12 15V3m-5 5 5-5 5 5M3 16v5h18v-5',
  folder:'M2 5h8l2 3h10v12H2z',info:'M22 12a10 10 0 1 0-20 0 10 10 0 0 0 20 0M12 11v5m0-9h.01',
};
function glyph(icon) {
  const template = document.createElement('template');
  template.innerHTML = `<svg aria-hidden="true" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" fill="${['play','stop'].includes(icon) ? 'currentColor' : 'none'}"><path d="${icons[icon]}"/></svg>`;
  return template.content.firstElementChild;
}
for (const el of all('[data-icon]')) el.prepend(glyph(el.dataset.icon));
landscape($('scene'));
const filePanel = fileBrowser(size, glyph);

let account = 'local';
let playerDomain;
let support, plan, session, current, runningSince, lock, toastTimer;
let phase = 'idle';
let page = 'home';
let busy = false;
let restarting = false;
let stats = [];
let nextConfig = 0;
const selected = () => $('server').value;
const pluginUI = pluginPanel({selected, work, toast, failure, glyph,
  openFolder:() => show('files',['plugins']), refreshServer:refresh, legacy:() => !current?.pluginRuntime});
const resources = () => rt.defaults({
  memoryMiB: Number($('memory').value) || undefined,
  cores: Number($('cores').value) || undefined,
});
const text = (id, value) => { $(id).textContent = value; };
const pref = (key, value) => {
  const name = `acloud:${account}:${key}`;
  try {
    if (value === undefined) return localStorage.getItem(name);
    if (value === null) localStorage.removeItem(name);
    else localStorage.setItem(name, value);
  } catch { return null; }
};
const stamp = () => new Date().toLocaleTimeString('vi-VN', {hour12:false});
function toast(message) {
  clearTimeout(toastTimer);
  text('toast', message);
  $('toast').hidden = false;
  toastTimer = setTimeout(() => { $('toast').hidden = true; }, 4500);
}
function print(value, system = false) {
  const out = $('console');
  const bottom = out.scrollHeight - out.scrollTop - out.clientHeight < 12;
  if (system) {
    const tag = document.createElement('span');
    tag.textContent = `[${stamp()}]  `;
    out.append(tag);
  }
  out.append(value.replace(/§[0-9a-fk-or]/gi, '') + (system ? '\n' : ''));
  while (out.childNodes.length > 800) out.firstChild.remove();
  if (bottom) out.scrollTop = out.scrollHeight;
}
function failure(error) {
  if (error.name === 'AbortError') return;
  const msg = ({
    'another-running':'Đã có máy chủ đang chạy trong tab khác.',
    'busy':'Máy chủ đang được dùng ở tab khác.',
    'no-world':'Hãy khởi động máy chủ để tạo thế giới trước khi sao lưu.',
    'storage-full':'Thiết bị không đủ dung lượng. Hãy giải phóng bộ nhớ lưu trữ.',
    'eula':'Cần đồng ý với EULA của Minecraft để khởi động.',
  })[error.code] ?? error.message;
  print(msg, true);
  toast(msg);
}

function controls() {
  const has = Boolean(selected());
  const idle = phase === 'idle' && !busy;
  const canEdit = has && idle && !current?.running;
  pluginUI.controls(canEdit);
  const live = phase === 'running' && session?.running;
  $('server').disabled = !idle || !has;
  $('measure').disabled = !has || busy || measuring;
  $('create').disabled = !idle;
  $('start').hidden = phase === 'running' || phase === 'stopping';
  $('start').disabled = !canEdit;
  $('stop').hidden = !session || phase === 'idle';
  $('stop').disabled = phase === 'stopping' || busy;
  $('restart').hidden = !live;
  $('restart').disabled = busy;
  $('quick-config').hidden = !!session;
  $('quick-config').disabled = !has;
  for (const id of ['line','send']) $(id).disabled = !live;
  for (const id of ['rename','remove','upload','import','attach','detach','memory','cores']) $(id).disabled = !canEdit;
  for (const id of ['export-server','export-world','sync']) $(id).disabled = busy || !(canEdit || live);
  for (const el of $('options').elements) el.disabled = !canEdit || el.dataset.fixed === 'true';
  if (phase === 'idle') status(current?.running ? 'Đang chạy ở tab khác' : has ? 'Đã dừng' : 'Chưa có máy chủ');
}
function status(label, state = '') {
  text('status', label);
  $('status').dataset.state = state;
}
async function work(action) {
  if (busy) return;
  busy = true;
  controls();
  try { await loadingConfig; await action(); } catch (err) { failure(err); }
  finally { busy = false; controls(); }
}
function drawer(open) {
  document.body.classList.toggle('drawer', open);
  $('menu').setAttribute('aria-expanded', String(open));
  $('shade').hidden = !open;
}
let loadingConfig = Promise.resolve();
function show(view, path = []) {
  if (page === 'files') filePanel.hide();
  page = view;
  drawer(false);
  for (const el of all('[data-view]')) el.hidden = !el.dataset.view.split(' ').includes(view);
  for (const el of all('[data-page]')) {
    if (el.dataset.page === view) {
      el.setAttribute('aria-current', 'page');
      text('page-title', el.childNodes[1].textContent.trim());
    } else el.removeAttribute('aria-current');
  }
  document.querySelector('.columns').classList.toggle('full', view === 'terminal');
  $('hero').hidden = view !== 'home';
  $('console').scrollTop = $('console').scrollHeight;
  window.scrollTo(0, 0);
  if (page === 'config') { updateResources(); loadingConfig = loadConfig(); }
  if (page === 'plugins') pluginUI.refresh();
  if (page === 'files') filePanel.show(selected(),path);
  if (page === 'backups') folderInfo().catch(failure);
}
function size(bytes) {
  if (bytes < 1024) return bytes + ' B';
  const power = Math.min(3, Math.floor(Math.log2(bytes) / 10));
  return (bytes / 1024 ** power).toFixed(1) + ' ' + ['B','KiB','MiB','GiB'][power];
}
function storage({ quota, usage, free } = {}) {
  const bar = $('disk-bar');
  bar.hidden = !quota;
  text('storage', quota ? `${size(free)} / ${size(quota)}` : 'Không rõ');
  const [amount, unit] = quota ? size(usage).split(' ') : ['—'];
  text('disk', amount);
  text('disk-limit', quota ? `${unit} / ${size(quota)}` : 'Chưa rõ hạn mức');
  if (quota) {
    bar.max = quota;
    bar.value = usage;
    bar.setAttribute('aria-valuetext', `${size(usage)} trên ${size(quota)}`);
  }
}

// Ignore late measurements from a previously selected server. Reads use
// metadata only and run on selection, startup, shutdown and quota updates.
let measuring = false;
let measurement = 0;
async function measureFiles() {
  const id = selected();
  const ticket = ++measurement;
  measuring = !!id;
  $('measure').disabled = true;
  if (!id) return text('server-size', '—');
  try {
    const bytes = await rt.storage.serverBytes(id);
    if (ticket === measurement && id === selected()) text('server-size', size(bytes));
  } catch {
    if (ticket === measurement && id === selected()) text('server-size', 'Chưa đo được');
  } finally {
    if (ticket === measurement) {
      measuring = false;
      $('measure').disabled = busy || !selected();
    }
  }
}
function refreshStorage() {
  rt.storage.estimate().then(storage, () => storage());
  measureFiles();
}

function coreOptions() {
  const auto = rt.defaults({ memoryMiB: Number($('memory').value) || undefined });
  const saved = Number(pref('cores:'+selected()));
  $('cores').replaceChildren(new Option('Tự động · ' + auto.cores + ' luồng', ''));
  for (let i = 1; i <= auto.maxCores; i++) $('cores').add(new Option(i + ' luồng', i));
  if (Number.isInteger(saved) && saved > 0) {
    $('cores').value = String(Math.min(saved, auto.maxCores));
    if (saved > auto.maxCores) {
      pref('cores:'+selected(), $('cores').value);
      return true;
    }
  }
  return false;
}
function updateResources() {
  const { memoryMiB, cores, maxCores } = resources();
  const device = support.device;
  const label = cores + ' luồng CPU · ' + memoryMiB + ' MiB RAM';
  text('resource-summary', label);
  text('resource-note', label + (phase === 'idle' ? ' · Tự lưu cho lần khởi động tiếp theo.' : ' · Dừng máy chủ để thay đổi.'));
  const limit = device.reportedCores ? '/ ' + device.reportedCores + ' luồng' : 'luồng dự phòng';
  text('cpu', cores);
  text('cpu-limit', limit);
  $('cpu-bar').hidden = !device.reportedCores;
  $('cpu-bar').max = device.cores;
  $('cpu-bar').value = cores;
  text('threads', cores + ' ' + limit);
  text('allocation', memoryMiB + ' MiB');
  text('ram-limit', '/ ' + memoryMiB + ' MiB');
  $('ram-bar').max = memoryMiB;
  text('device', device.mobile ? 'Điện thoại / máy tính bảng' : 'Máy tính');
  const cpuInfo = device.reportedCores
    ? `Trình duyệt báo ${device.reportedCores} luồng CPU khả dụng${device.memoryGiB ? ' và khoảng '+device.memoryGiB+' GiB RAM' : ''}.`
    : 'Trình duyệt không báo số luồng CPU. Máy chủ dùng 1 luồng dự phòng.';
  const stackNote = maxCores < device.cores
    ? ` Với mức RAM này, WebAssembly còn đủ vùng nhớ cho tối đa ${maxCores} luồng.` : '';
  text('device-note', cpuInfo + stackNote +
    ' Máy chủ dùng số luồng đã chọn để chia việc. Trình duyệt điều phối thời gian CPU.' +
    (memoryMiB > plan.memoryMiB || cores > plan.cores ? ' Mức này cao hơn đề xuất. Thiết bị có thể nóng hoặc đóng tab.' : ''));
}
function players(count, max, names) {
  text('online', count);
  text('count', count);
  text('max-players', max ? '/ ' + max : '');
  $('players-bar').max = max || 1;
  $('players-bar').value = count;
  if (!names) return;
  $('player-list').replaceChildren(...(names.length ? names : ['Chưa có người chơi trực tuyến.']).map(name => {
    const li = document.createElement('li');
    li.textContent = name;
    return li;
  }));
}
function metrics(event) {
  const used = Math.round(event.memoryUsed / 1048576);
  text('ram', used);
  $('ram-bar').value = used;
  text('tps', event.tps.toFixed(1));
  $('tps-bar').value = event.tps;
  text('mspt', event.mspt + ' / 50 ms');
  $('tick-bar').value = event.mspt;
  $('tick-bar').classList.toggle('over', event.mspt > 50);
  text('chunks', event.chunks);
  text('entities', event.entities);
  text('reserved', size(event.memoryReserved ?? event.memoryUsed));

  players(event.players, event.maxPlayers);
  stats.push(event.tps);
  if (stats.length > 60) stats.shift();
  $('no-data').hidden = true;
  const points = stats.map((tps, i) =>
    `${i * 600 / Math.max(1, stats.length - 1)},${124 - Math.min(20, tps) * 6}`).join(' ');
  $('series').setAttribute('points', points);
  $('area').setAttribute('points', stats.length > 1 ? '0,124 ' + points + ' 600,124' : '');
  text('last-stat', stats.length + ' lần cập nhật gần nhất · ' + stamp() +
    '. Số liệu tạm ngưng khi máy chủ nghỉ.');
}
let bedrockPort = 0;
function showBedrock() {
  const address = $('address').textContent;
  $('crossplay-address').hidden = !address || !current?.bedrock;
  if (address && current?.bedrock) {
    text('crossplay-address', bedrockPort ?
      'Bedrock · ' + address.split(':')[0] + ' · Cổng ' + bedrockPort :
      'Bedrock · Đang kết nối lại với relay…');
  }
}
function tunnel(state, address, message) {
  const labels = { connecting:'Đang kết nối…', offline:'Relay ngoại tuyến', reconnecting:'Đang kết nối lại…', captcha:'Cần xác minh' };
  const ready = state === 'online' && address;
  $('relay-state').hidden = Boolean(ready);
  $('address').hidden = !ready;
  text('address', ready ? address : '');
  text('relay-state', ready ? '' : labels[state] ?? 'Có sau khi khởi động');
  if (message) print(message, true);
  $('copy-address').disabled = !ready;
  if (!ready) bedrockPort = 0;
  showBedrock();
}
function resetStats() {
  stats = [];
  runningSince = null;
  $('series').removeAttribute('points');
  $('area').removeAttribute('points');
  $('no-data').hidden = false;
  for (const id of ['mspt','chunks','entities','reserved','tps']) text(id, '—');
  text('ram', '0');
  text('last-stat', '');
  text('uptime', '00:00:00');
  text('time-caption', 'Chưa hoạt động');
  $('tick-bar').value = $('ram-bar').value = $('tps-bar').value = 0;
  players(0, pref('compact:'+selected()) ? 6 : Number(pref('max:'+selected())), []);
  tunnel('');
}
setInterval(() => {
  if (!runningSince) return;
  const seconds = Math.floor((Date.now() - runningSince) / 1000);
  text('uptime', [Math.floor(seconds/3600), Math.floor(seconds/60)%60, seconds%60].map(x=>String(x).padStart(2,'0')).join(':'));
}, 1000);

async function refresh(id = selected()) {
  const list = await rt.servers.list();
  $('server').replaceChildren(...list.map(s => new Option(s.name, s.id)));
  current = list.find(s=>s.id === id) ?? list[0];
  if (current) $('server').value = current.id;
  else $('server').add(new Option('Chưa có máy chủ',''));
  text('game-version', current?.pluginRuntime ? '26.4.1' : '26.4');
  text('title', current?.name ?? 'Tạo máy chủ đầu tiên');
  $('title').title = current?.name ?? '';
  pref('selected', selected());
  controls();
}
async function switchServer(id) {
  pluginUI.reset();
  if (page === 'files') filePanel.hide();
  await refresh(id);
  const memory = Number(pref('memory:'+selected()));
  $('memory').value = rt.MEMORY_CHOICES.includes(memory) ? String(memory) : '';
  coreOptions();
  text('server-size', '…');
  refreshStorage();
  $('wake').checked = support.mobile && pref('wake:'+selected()) !== 'off';
  updateResources();
  resetStats();
  text('console', '');
  print(current ? 'Đã chọn ' + current.name + '.' : 'Nhấn Tạo máy chủ để bắt đầu.', true);
  if (current && !current.running) print('Sẵn sàng khởi động trên thiết bị này.', true);
  text('warning', '');
  $('warning').hidden = true;
  if (current?.migratePlugins && !current.running) {
    try { await rt.plugins.migrate(current.id); } catch (error) { failure(error); }
  }
  if (page === 'config') loadingConfig = loadConfig();
  if (page === 'plugins') pluginUI.refresh();
  if (page === 'files') filePanel.show(selected());
  if (page === 'backups') await folderInfo();
}
async function create(name) {
  const entry = await rt.servers.create({ name });
  // Only brand new worlds get a compact profile. Never overwrite imports.
  if (plan.compact) pref('compact:'+entry.id, 'new');
  return entry.id;
}
function compactDefaults() {
  return { 'view-distance':resources().viewDistance, 'simulation-distance':3, 'max-players':6 };
}
async function loadConfig() {
  const ticket = ++nextConfig;
  const id = selected();
  $('options').hidden = true;
  if (!id || phase !== 'idle' || current?.running) {
    text('config-state', id ? 'Dừng máy chủ để sửa thiết lập.' : 'Tạo máy chủ trước khi cấu hình.');
    return;
  }
  text('config-state', 'Đang đọc cấu hình…');
  try {
    const values = await rt.settings.get(id, e => {
      if (ticket !== nextConfig) return;
      if (phase === 'starting') preparing(e);
      else text('config-state', preparationLabel(e));
    });
    if (ticket !== nextConfig || id !== selected() || phase !== 'idle') return;
    if (pref('compact:'+id) && !values['world-exists']) Object.assign(values, compactDefaults());
    for (const el of $('options').elements) {
      if (!el.name) continue;
      if (el.type === 'checkbox') el.checked = values[el.name];
      else el.value = values[el.name];
      el.dataset.fixed = String(el.name === 'level-seed' && values['world-exists']);
    }
    text('config-state', 'Lưu thay đổi trước khi khởi động máy chủ.');
    $('options').hidden = false;
    controls();
  } catch (err) {
    if (ticket === nextConfig) text('config-state', err.message);
  }
}
async function folderInfo() {
  const folder = current?.folder;
  text('folder-state', folder ? 'Đang liên kết với ' + folder.name : 'Chưa liên kết thư mục.');
  $('sync').hidden = $('detach').hidden = !folder;
  $('attach').hidden = !!folder;
}

let requestingLock = false;
async function wakeScreen() {
  if (!support.mobile || requestingLock || lock || !navigator.wakeLock || document.hidden || !$('wake').checked || phase === 'idle') return;
  requestingLock = true;
  try {
    const token = await navigator.wakeLock.request('screen');
    if (phase === 'idle' || !$('wake').checked) return await token.release();
    lock = token;
    token.addEventListener('release', () => { if (lock === token) lock = null; });
  } catch { print('Không thể giữ màn hình sáng. Hãy tắt tự động khóa màn hình khi chơi.', true); }
  finally { requestingLock = false; }
}
function releaseScreen() {
  lock?.release().catch(()=>{});
  lock = null;
}
function warning(message) {
  text('warning', message);
  $('warning').hidden = !message;
}
function captcha(url) {
  $('captcha').hidden = !url;
  if (url && /^https:\/\//.test(url)) $('captcha-link').href = url;
  else $('captcha-link').removeAttribute('href');
}
function preparationLabel(e) {
  if (e.stage === 'download') {
    const amount = e.bytes ? ' · ' + (e.bytes / 1048576).toFixed(1) + ' MiB' : '…';
    return (e.attempt ? 'Đang tải lại' : 'Đang tải WASM') + amount;
  }
  return ({
    files:'Đang mở thư mục…', compile:'Đang biên dịch WASM…', settings:'Đang đọc cấu hình…',
    plugins:'Đang nạp plugin…', worker:'Đang mở máy chủ…',
  })[e.stage];
}
function preparing(e) {
  if (phase !== 'starting') return;
  const label = preparationLabel(e);
  status(label, 'busy');
  if (!e.bytes || e.stage === 'compile') print(label, true);
}
function onEvent(e) {
  switch (e.event) {
    case 'preparing': preparing(e); break;
    case 'plugin-status': pluginUI.status(e); break;
    case 'starting': status(`Đang khởi động · ${e.percent}%`, 'busy'); break;
    case 'ready':
      if (phase === 'stopping') return;
      phase = 'running';
      runningSince = Date.now();
      text('time-caption', 'Từ ' + stamp());
      status('Đang chạy', 'running');
      if (page === 'files') filePanel.show(selected());
      refreshStorage();
      controls();
      break;
    case 'captcha': captcha(e.url); break;
    case 'bedrock': bedrockPort = e.port; showBedrock(); break;
    case 'tunnel':
      if (e.state !== 'captcha') captcha('');
      tunnel(e.state, e.address, e.message);
      break;
    case 'players': players(e.online, e.max, e.names); pref('max:'+selected(), e.max); break;
    case 'stats': metrics(e); break;
    case 'storage':
      storage(e);
      if (phase === 'running' && !measuring && !document.hidden) measureFiles();
      break;
    case 'storage-full': warning('Không đủ dung lượng lưu thế giới. Hãy giải phóng bộ nhớ trước khi dừng.'); break;
    case 'storage-ok': warning(''); break;
    case 'stopping':
      phase = 'stopping';
      status('Đang lưu và dừng…', 'busy');
      controls();
      break;
  }
}
async function ended(code, error) {
  const restart = restarting && !code && !error;
  restarting = false;
  session = null;
  phase = 'idle';
  releaseScreen();
  resetStats();
  captcha('');
  print('Máy chủ đã dừng (mã ' + code + ').', true);
  if (error || code) warning(String(error || 'Máy chủ dừng bất thường. Kiểm tra Console và mức RAM đã chọn.'));
  await refresh();
  refreshStorage();
  updateResources();
  if (page === 'files') filePanel.show(selected());
  if (restart) await start();
  else if (page === 'config') loadingConfig = loadConfig();
}
async function start() {
  if (!selected() || phase !== 'idle') return;
  const id = selected();
  const { memoryMiB, cores } = resources();
  pluginUI.reset();
  if (page === 'plugins') pluginUI.refresh();
  phase = 'starting';
  status('Đang kiểm tra bộ nhớ…', 'busy');
  controls();
  warning('');
  wakeScreen();
  try {
    await loadingConfig;
    await rt.storage.persist().catch(()=>{});
    if ((await rt.folder.status(id)).permission === 'prompt') await rt.folder.permit(id);
    print(`Khởi động với ${memoryMiB} MiB RAM · ${cores} luồng CPU.`, true);
    if (pref('compact:'+id)) {
      const config = await rt.settings.get(id, preparing);
      if (!config['world-exists']) {
        await rt.settings.set(id, compactDefaults());
        pref('max:'+id, 6);
      }
      pref('compact:'+id, null);
    }
    const check = await rt.tunnel.captcha(id);
    if (check) {
      status('Chờ xác minh', 'busy');
      captcha(check.url);
      if (!await check.solved()) throw new Error('Xác minh hết hạn. Hãy thử lại.');
      captcha('');
    }
    const started = await rt.start(id, {
      eulaAccepted: $('eula').checked, memoryMiB, cores, tunnelTicket:check?.ticket,
      onOutput: value => print(value), onEvent,
      onExit: (code, error) => ended(code, error).catch(failure),
    });
    if (started.running) session = started;
  } catch (error) {
    phase = 'idle';
    releaseScreen();
    captcha('');
    warning(error.message);
    failure(error);
  } finally { controls(); }
}
async function exportServer(what) {
  const id = selected();
  if (globalThis.showSaveFilePicker) {
    const handle = await showSaveFilePicker({ suggestedName: `soulshale-${what}.zip` });
    const bytes = await rt.zip.exportTo(id, await handle.createWritable(), { what });
    toast(`Đã lưu ${size(bytes)}.`);
    return;
  }
  const file = await rt.zip.exportFile(id, { what });
  const link = document.createElement('a');
  link.href = URL.createObjectURL(file);
  link.download = file.name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 60000);
}

function bind() {
  $('menu').onclick = () => drawer(true);
  $('shade').onclick = () => drawer(false);
  addEventListener('keydown', e=>{ if(e.key==='Escape') drawer(false); });
  for (const el of all('[data-page],[data-goto]')) el.onclick = () => show(el.dataset.page || el.dataset.goto);
  for (const el of all('[data-close]')) el.onclick = () => el.closest('dialog').close();
  for (const el of all('[data-open]')) el.onclick = () => { drawer(false); $(el.dataset.open).showModal(); };
  $('expand').onclick = () => show(page === 'terminal' ? 'home' : 'terminal');
  $('clear').onclick = () => text('console','');
  $('server').onchange = () => work(()=>switchServer(selected()));
  $('copy-address').onclick = async () => {
    try {
      await navigator.clipboard.writeText($('address').textContent);
      toast('Đã sao chép địa chỉ');
    } catch { toast('Hãy chọn địa chỉ và sao chép thủ công.'); }
  };
  function previewAddress() {
    const name = $('server-name').value.trim();
    $('name-preview').hidden = !playerDomain || !name;
    if (!playerDomain || !name) return;
    const label = rt.serverLabel(name);
    text('name-preview', `Địa chỉ dự kiến khi khởi động là ${label}.${playerDomain}. Nếu trùng tên, máy chủ sẽ nhận thêm số ở cuối.`);
  }
  $('server-name').oninput = previewAddress;
  let rename = false;
  for (const action of ['create','rename']) $(action).onclick = () => {
    rename = action === 'rename';
    $('server-name').value = rename ? current.name : '';
    previewAddress();
    text('editor-title', rename ? 'Đổi tên máy chủ' : 'Tạo máy chủ');
    $('editor').showModal();
    $('server-name').focus();
  };
  $('name-form').onsubmit = event => {
    event.preventDefault();
    const name = $('server-name').value.trim();
    if (!name) return;
    $('editor').close();
    work(async()=>{
      if (rename) {
        await rt.servers.rename(selected(),name);
        await refresh();
      } else {
        const id = await create(name);
        show('home');
        await switchServer(id);
      }
    });
  };
  $('remove').onclick = () => {
    if (confirm('Xóa vĩnh viễn máy chủ “' + current.name + '” cùng dữ liệu thế giới trên thiết bị này?')) work(async()=>{
      await rt.servers.remove(selected());
      show('home');
      await switchServer('');
    });
  };
  $('memory').onchange = () => {
    pref('memory:'+selected(), $('memory').value);
    const adjusted = coreOptions();
    updateResources();
    toast(adjusted ? 'Đã điều chỉnh số luồng để đủ vùng nhớ WebAssembly.' : 'Đã ghi nhớ mức RAM cho máy chủ này.');
  };
  $('cores').onchange = () => {
    pref('cores:'+selected(), $('cores').value);
    updateResources();
    toast('Đã ghi nhớ số luồng CPU cho máy chủ này.');
  };
  $('measure').onclick = refreshStorage;
  $('wake').onchange = () => {
    pref('wake:'+selected(), $('wake').checked ? 'on' : 'off');
    if ($('wake').checked) wakeScreen();
    else releaseScreen();
  };
  $('options').onsubmit = event => {
    event.preventDefault();
    const values = {};
    for (const el of $('options').elements) {
      if (!el.name || el.disabled) continue;
      values[el.name] = el.type === 'checkbox' ? el.checked : el.type === 'number' ? Number(el.value) : el.value;
    }
    work(async()=>{
      await rt.settings.set(selected(),values);
      pref('compact:'+selected(), null);
      pref('max:'+selected(), values['max-players']);
      players(0, values['max-players'], []);
      refreshStorage();
      toast('Đã lưu cấu hình thế giới.');
    });
  };
  $('start').onclick = () => {
    const { memoryMiB, cores } = resources();
    text('launch-info', current.name + ' · ' + memoryMiB + ' MiB · ' + cores + ' luồng CPU');
    text('launch-note', $('hint').textContent);
    $('mobile-plan').hidden = !pref('compact:'+selected());
    text('mobile-plan', 'Thế giới mới dùng tầm nhìn ' + resources().viewDistance + ' chunk, mô phỏng 3 chunk và tối đa 6 người. Bạn có thể sửa trong Cấu hình.');
    $('boot').showModal();
  };
  $('launch').onsubmit = event => {
    event.preventDefault();
    $('boot').close();
    start();
  };
  $('stop').onclick = () => { onEvent({event:'stopping'}); session.stop(); };
  $('restart').onclick = () => { restarting = true; $('stop').click(); };
  $('command').onsubmit = event => {
    event.preventDefault();
    const line = $('line').value.trim();
    if (line && session) {
      print('> ' + line + '\n');
      session.send(line);
    }
    $('line').value = '';
  };
  for (const type of ['world','server']) $('export-'+type).onclick = () => work(()=>exportServer(type));
  $('upload').onclick = () => $('import').click();
  $('import').onchange = e => {
    const file = e.target.files[0];
    e.target.value = '';
    if (file && confirm('Thay toàn bộ dữ liệu máy chủ đang chọn bằng bản sao lưu này?')) work(async()=>{
      await rt.zip.importFrom(selected(), file);
      pref('compact:'+selected(), null);
      pref('max:'+selected(), null);
      await switchServer(selected());
      toast('Đã khôi phục máy chủ.');
    });
  };
  $('attach').onclick = () => work(async()=>{
    await rt.folder.attach(selected(),await showDirectoryPicker({mode:'readwrite'}));
    await refresh();
    await folderInfo();
  });
  $('detach').onclick = () => work(async()=>{
    await rt.folder.detach(selected());
    await refresh();
    await folderInfo();
  });
  $('sync').onclick = () => work(async()=>{
    await rt.folder.sync(selected());
    toast('Đã đồng bộ thư mục.');
  });
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) {
      wakeScreen();
      if (phase === 'idle' && !busy) {
        const before = selected();
        refresh().then(() => {
          if (before !== selected()) return switchServer(selected());
          if (page === 'plugins') pluginUI.refresh();
        }).catch(failure);
      }
    }
  });
  addEventListener('beforeunload', event => {
    if (session) { event.preventDefault(); event.returnValue = true; }
  });
}
function manageAccount(request) {
  $('security-open').hidden = false;
  text('security-user', account);
  $('security-name').value = account;
  const form = $('password-form');
  const feedback = $('security-status');
  const buttons = [$('change-pass'), $('logout'), $('logout-others')];
  let leaving = false;
  function signOut() {
    if (leaving) return;
    leaving = true;
    restarting = false;
    document.body.inert = true;
    for (const dialog of all('dialog[open]')) dialog.close();
    if (phase !== 'idle') toast('Phiên đã kết thúc. Đang lưu máy chủ…');
    const finish = () => {
      if (phase === 'idle' && !busy) return location.replace('/login.html');
      if (session && phase !== 'stopping') {
        onEvent({event:'stopping'});
        session.stop();
      }
      setTimeout(finish, 250);
    };
    finish();
  }
  async function verify() {
    if (leaving) return;
    try {
      const response = await fetch('/relay/config', { cache:'no-store', signal:AbortSignal.timeout(8000) });
      if (response.status === 401 || (response.ok && (await response.json()).user !== account)) signOut();
    } catch { /* A transient network failure must not shut down a world. */ }
  }
  const channel = typeof BroadcastChannel === 'function' ? new BroadcastChannel('acloud-session') : null;
  if (channel) channel.onmessage = verify;
  addEventListener('pageshow', verify);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) verify(); });
  setInterval(() => { if (!document.hidden || session) verify(); }, 30000);

  function message(value, success = false) {
    feedback.toggleAttribute('data-ok', success);
    feedback.textContent = value;
    feedback.hidden = false;
    feedback.scrollIntoView({block:'nearest'});
  }
  $('security').onclose = () => { form.reset(); feedback.hidden = true; };
  async function perform(action, data = {}) {
    if (buttons[0].disabled) return;
    if (action === 'logout' && (phase !== 'idle' || busy)) return message('Hãy dừng máy chủ và chờ lưu xong trước khi đăng xuất.');
    if (action === 'others' && !confirm('Ngắt kết nối và đăng xuất tất cả thiết bị khác?')) return;
    for (const button of buttons) button.disabled = true;
    try {
      await request(action, { user:account, ...data });
      form.reset();
      if (action === 'logout') {
        channel?.postMessage('logout');
        signOut();
      } else {
        message(action === 'others' ? 'Đã đăng xuất các thiết bị khác.' : 'Đã đổi mật khẩu và đăng xuất các thiết bị khác.', true);
      }
    } catch (error) {
      message(error.message);
      verify();
    } finally {
      for (const button of buttons) button.disabled = false;
    }
  }
  form.onsubmit = event => {
    event.preventDefault();
    if ($('new-pass').value !== $('again-pass').value) return message('Hai mật khẩu mới chưa khớp.');
    perform('password', { password:$('old-pass').value, next:$('new-pass').value });
  };
  $('logout').onclick = () => perform('logout');
  $('logout-others').onclick = () => perform('others');
}

async function init() {
  support = await rt.support();
  if (!support.ok) {
    throw new Error('Trình duyệt thiếu ' + support.missing.join(', ') +
      '. Hãy mở đường dẫn HTTPS trong Chrome hoặc Safari mới nhất. Trang cần bật COOP và COEP.');
  }
  plan = rt.devicePlan(support.device);
  const fingerprint = document.querySelector('meta[name="soulshale-relay"]');
  if (fingerprint?.content === 'platform') {
    const response = await fetch('/relay/config', {
      credentials:'same-origin', cache:'no-store', redirect:'error', signal:AbortSignal.timeout(10000),
    });
    if (response.status === 401) return location.replace('/login.html');
    if (!response.ok) throw new Error('Không thể tải tài khoản. Hãy đăng nhập lại.');
    const config = await response.json();
    if (!config.user || !config.fingerprint) throw new Error('Thiếu cấu hình relay.');
    rt.init({ relayFingerprint:config.fingerprint, account:config.user, bedrock:config.bedrock });
    account = config.user;
    playerDomain = config.domain;
    manageAccount((await import('./access.js')).request);
    text('account', account);
    text('avatar', account[0].toUpperCase());
    text('account-info', 'Tối đa ' + config.perUser + ' máy chủ chạy');
  } else if (fingerprint) {
    rt.init({ relayFingerprint:fingerprint.content });
  } else if (rt.developer) {
    const params = new URLSearchParams(location.search);
    rt.configure({ gateway:params.get('gateway') ?? undefined, apiRelay:params.get('api-relay') ?? undefined,
      captcha:params.get('captcha') ?? undefined });
  }
  $('memory').add(new Option('Tự động · ' + plan.memoryMiB + ' MiB',''));
  for (const m of rt.MEMORY_CHOICES) $('memory').add(new Option(m+' MiB',m));
  $('wake-label').hidden = !support.mobile || !navigator.wakeLock;
  $('folder').hidden = !support.folder;
  if (support.mobile) $('hint').lastChild.textContent = 'Giữ tab ở phía trước và màn hình sáng. Khóa điện thoại hoặc chuyển ứng dụng có thể làm máy chủ bị tạm dừng.';
  // A local metadata entry only. No world, EULA acceptance or network
  // registration until the owner chooses to start it.
  await navigator.locks.request('acloud:first:'+account,async()=>{
    if (!pref('initialized') && !(await rt.servers.list()).length) await create('Máy chủ của tôi');
    pref('initialized', '1');
  });
  await switchServer(pref('selected'));
  bind();
  $('sidebar').inert = false;
  document.querySelector('.topbar').inert = false;
  show('home');
  $('setup').hidden = false;
}
init().catch(error=>{
  text('unsupported',error.message);
  $('unsupported').hidden = false;
  $('setup').hidden = true;
  $('create').disabled = true;
});
