import { catalog } from './builtins.js';
import { plugins } from './runtime.js';
import { maxBytes, maxPlugins, permissions, cpuOptions, ramOptions } from './plugin-api.js';

const $ = id => document.getElementById('plugin-' + id);
function node(tag, text, style = '') {
  const el = document.createElement(tag);
  el.textContent = text;
  el.className = style;
  return el;
}

export function pluginPanel({ selected, work, toast, failure, refreshServer, legacy }) {
  const live = new Map();
  const rows = new Map();
  let editable = false, items = [], version = 0;
  const commands = p => p.commands.map(c => '/ac ' + c).join(' · ');
  let featureId, saved = [];
  function controls(canEdit) {
    const allowed = canEdit && featureId === selected();
    for (const el of $('catalog').querySelectorAll('input')) el.disabled = !allowed || el.dataset.unavailable === 'true';
    $('apply').disabled = !allowed;
    editable = canEdit;
    $('upload').disabled = $('demo').disabled = !editable || items.length >= maxPlugins;
    $('demo').hidden = items.some(p => p.id === 'welcome');
    for (const button of $('list').querySelectorAll('button')) button.disabled = !editable;
    const total = items.reduce((n,p) => n + (p.enabled ? p.ram : 0), 0);
    $('hint').textContent = items.length + '/8 plugin · Giới hạn RAM đã chọn ' + total + '/128 MiB' +
      (editable ? '' : ' · Chỉ chỉnh sửa khi máy chủ đã dừng và không bận.');
  }
  function status(detail) {
    live.set(detail.id, detail);
    const row = rows.get(detail.id);
    if (row) row(detail);
  }
  function render(p) {
    const card = node('section', '', 'plugin-row');
    const title = node('h3', p.name + ' · ' + p.version);
    const badge = node('span', '', 'plugin-state');
    const resources = node('div', '', 'muted');
    const error = node('div', '', 'plugin-error');
    const actions = node('div', '', 'actions');
    function button(label, action) {
      const button = node('button', label);
      button.onclick = action;
      actions.append(button);
    }
    const id = selected();
    button(p.enabled ? 'Tắt' : 'Bật', () => work(async () => {
      await plugins.configure(id, p.id, {...p, enabled:!p.enabled});
      live.delete(p.id);
      await refresh();
    }));
    button('Cấu hình', () => edit(p));
    button('Gỡ', () => {
      if (!confirm('Gỡ ' + p.name + ' và xóa tệp plugin đã cài?')) return;
      work(async () => {
        await plugins.remove(id, p.id, p.hash);
        live.delete(p.id);
        await refresh();
      });
    });
    title.append(badge);
    card.append(title, resources);
    if (p.grants.includes('commands')) card.append(node('code',commands(p)));
    card.append(error, actions);
    function update(e = {}) {
      badge.dataset.state = e.state || '';
      badge.textContent = ({loaded:'Đã nạp',running:'Đang chạy',error:'Lỗi',stopped:'Đã dừng'})[e.state] ||
        (p.enabled ? 'Đã bật' : 'Đã tắt');
      resources.textContent = 'RAM ' + (e.used != null ? (e.used/1048576).toFixed(2) + ' / ' : '') +
        p.ram + ' MiB · ' + (e.duration != null ? 'Lần cuối ' + e.duration.toFixed(2) + ' ms · ' : '') +
        'Tối đa ' + p.cpu + ' ms/giây';
      error.textContent = e.error || '';
    }
    rows.set(p.id, update);
    update(live.get(p.id));
    return card;
  }
  function builtins(id, config) {
    saved = config.enabled;
    featureId = id;
    $('catalog').replaceChildren(...catalog.map(p => {
      const card = node('section','','feature');
      const label = node('label',p.name,'check');
      const input = node('input','');
      input.type = 'checkbox';
      input.value = p.id;
      input.checked = saved.includes(p.id);
      const missing = p.id === 'crossplay' && !config.crossplay;
      if (missing && !input.checked) input.dataset.unavailable = 'true';
      input.onchange = () => {
        if (p.id === 'shop' && input.checked) $('catalog').querySelector('[value=economy]').checked = true;
        if (p.id === 'economy' && !input.checked) $('catalog').querySelector('[value=shop]').checked = false;
        $('note').textContent = 'Nhấn Lưu lựa chọn để áp dụng khi khởi động.';
      };
      label.append(input);
      card.append(label,node('div',missing ? 'Relay chưa bật cổng chơi chung.' : p.info,'muted'));
      if (p.commands.length) card.append(node('code',commands(p)));
      return card;
    }));
    $('note').textContent = 'Đã bật ' + saved.length + ' mục. Dừng máy chủ trước khi thay đổi.';
  }
  $('apply').onclick = () => {
    const id = selected();
    if (!editable || featureId !== id) return;
    const features = [...$('catalog').querySelectorAll(':checked')].map(el=>el.value);
    const upgrade = legacy() && features.length > 0;
    if (upgrade && !confirm('Chuyển máy chủ sang 26.4.1 để bật plugin? Hãy sao lưu trước. Tắt plugin sẽ không hạ phiên bản.')) return;
    if (!upgrade && legacy()) return;
    work(async()=>{
      await plugins.setFeatures(id,features,upgrade);
      await refreshServer(id);
      await refresh();
      toast('Đã lưu. Khởi động máy chủ để dùng plugin.');
    });
  };
  async function refresh() {
    const id = selected(), ticket = ++version;
    try {
      const [result, features] = id ? await Promise.all([plugins.list(id),plugins.features(id)]) :
        [[],{enabled:[],crossplay:false}];
      if (id !== selected() || ticket !== version) return;
      rows.clear();
      items = result;
      builtins(id,features);
      $('list').replaceChildren(...items.map(render));
      controls(editable);
    } catch (e) { failure(e); }
  }
  function edit(p, bytes) {
    const id = selected();
    const upgrade = Boolean(bytes && legacy());
    $('upgrade-note').hidden = !upgrade;
    $('upgrade').checked = false;
    $('save').disabled = upgrade;
    $('upgrade').onchange = () => { $('save').disabled = !$('upgrade').checked; };
    $('name').textContent = p.name + ' · ' + p.version;
    $('detail').textContent = [p.id + '.wasm',commands(p)].filter(Boolean).join(' · ');
    $('permissions').replaceChildren();
    for (const key of p.permissions) {
      const label = node('label',permissions[key],'check');
      const check = document.createElement('input');
      check.type = 'checkbox';
      check.value = key;
      check.checked = p.grants.includes(key);
      label.prepend(check);
      $('permissions').append(label);
    }
    if (!p.permissions.length) $('permissions').textContent = 'Không yêu cầu quyền bổ sung.';
    const choices = ramOptions.filter(n => n >= p.minimum);
    $('ram').replaceChildren(...choices.map(n => new Option(n + ' MiB',n)));
    $('ram').value = Math.max(p.ram,choices[0]);
    $('cpu').replaceChildren(...cpuOptions.map(n => new Option(n + ' ms/giây',n)));
    $('cpu').value = p.cpu;
    $('save').textContent = bytes ? 'Cài và bật' : 'Lưu';
    $('save').onclick = () => {
      const grants = [...$('permissions').querySelectorAll(':checked')].map(el => el.value);
      const options = { upgrade:upgrade && $('upgrade').checked, grants, ram:Number($('ram').value), cpu:Number($('cpu').value), enabled:p.enabled, hash:p.hash };
      $('editor').close();
      if (id !== selected() || !editable) return;
      work(async () => {
        if (bytes) {
          await plugins.install(id, bytes, options);
          await refreshServer(id);
        }
        else await plugins.configure(id,p.id,options);
        live.delete(p.id);
        await refresh();
        toast('Đã lưu plugin. Thay đổi áp dụng khi khởi động máy chủ.');
      });
    };
    $('editor').showModal();
  }
  async function review(bytes, demo = false) {
    const { manifest, minimum } = await plugins.inspect(bytes);
    edit({ ...manifest, minimum, ram:8, cpu:25, grants:demo ? ['commands'] : [], enabled:true },bytes);
  }
  $('upload').onclick = () => $('file').click();
  $('file').onchange = () => {
    const file = $('file').files[0];
    $('file').value = '';
    if (!file) return;
    work(async () => {
      if (!/\.wasm$/i.test(file.name) || file.size > maxBytes) throw Error('Chọn tệp .wasm tối đa 1 MiB.');
      await review(new Uint8Array(await file.arrayBuffer()));
    });
  };
  $('demo').onclick = () => work(async () => {
    const res = await fetch(new URL('./welcome.wasm',import.meta.url));
    if (!res.ok) throw Error('Không tải được plugin mẫu.');
    await review(new Uint8Array(await res.arrayBuffer()), true);
  });
  return { controls, refresh, status, reset() {
    version++;
    live.clear();
    rows.clear();
    items = [];
    featureId = undefined;
    $('catalog').replaceChildren();
    $('list').replaceChildren();
    controls(false);
  } };
}
