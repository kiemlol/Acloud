import { catalog } from './builtins.js';
import { identifyBuiltin, builtinFile } from './builtin-install.js';
import { plugins } from './runtime.js';
import { maxBytes, maxPlugins, permissions, cpuOptions, ramOptions } from './plugin-api.js';

const $ = id => document.getElementById('plugin-' + id);
function node(tag, text, style = '') {
  const el = document.createElement(tag);
  el.textContent = text;
  el.className = style;
  return el;
}

export function pluginPanel({ selected, work, toast, failure, refreshServer, legacy, glyph, openFolder }) {
  const live = new Map();
  const rows = new Map();
  let canChange = false, editable = false, items = [], version = 0;
  const commands = p => p.commands.map(c => '/ac ' + c).join(' · ');
  let featureId, saved;
  function controls(canEdit) {
    canChange = canEdit;
    editable = canEdit && featureId === selected();
    $('note').textContent = !selected() ? 'Hãy tạo máy chủ trước khi cài plugin.' : canEdit ?
      'Chọn plugin để xem chi tiết và cài đặt.' : 'Dừng máy chủ trước khi cài hoặc gỡ plugin.';
    for (const card of $('catalog').children) card.disabled = !featureId || featureId !== selected();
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
  const details = {
    essentials:['home','Điểm dịch chuyển và nhà'],
    permissions:['users','Nhóm và quyền người chơi'],
    economy:['coins','Số dư và chuyển xu'],
    auth:['shield','Kiểm soát truy cập'],
    shop:['shop','Cửa hàng vật phẩm'],
    versions:['server','Nhiều phiên bản Java'],
    bedrock:['globe','Chơi chung với Java'],
  };
  function builtins(id, config) {
    featureId = id;
    saved = config;
    const { installed, issues } = config;
    $('folder').hidden = !installed.length && !items.length;
    $('total').textContent = installed.length + '/' + catalog.length + ' đã cài';
    $('catalog').replaceChildren(...catalog.map(p => {
      const card = node('button','','feature');
      card.dataset.plugin = p.id;
      card.setAttribute('aria-haspopup','dialog');
      const [icon, summary] = details[p.id];
      const mark = node('span','','feature-icon');
      mark.append(glyph(icon));
      const copy = node('span','','feature-copy');
      const name = node('strong',p.name);
      copy.append(name,node('span',summary,'muted'));
      const has = installed.includes(p.id);
      const status = node('span',issues[p.id] ? 'Lỗi' : has ? 'Đã cài' : 'Chi tiết','feature-status');
      status.dataset.state = issues[p.id] ? 'error' : has ? 'installed' : '';
      status.append(glyph('right'));
      card.append(mark,copy,status);
      card.onclick = () => describe(p);
      return card;
    }));
  }
  function describe(p) {
    const id = featureId;
    if (!id || id !== selected()) return;
    const has = saved.installed.includes(p.id);
    const issue = saved.issues[p.id];
    const repair = issue === 'missing';
    const remove = has && !repair;
    const upgrade = !has && legacy();
    const needsEconomy = p.id === 'shop' && !saved.installed.includes('economy');
    const dialog = $('builtin');
    $('title').textContent = p.name;
    $('path').textContent = 'plugins/' + builtinFile(p);
    $('info').textContent = p.info;
    $('commands').textContent = commands(p);
    $('commands').hidden = !p.commands.length;
    const blocked = !editable ? 'Dừng máy chủ trước khi thay đổi plugin.' :
      remove && p.id === 'economy' && saved.installed.includes('shop') ? 'Gỡ AcloudShop trước khi gỡ AcloudEconomy.' :
      !has && p.id === 'bedrock' && !saved.bedrock ? 'Relay chưa bật cổng Bedrock.' : '';
    const note = blocked || (repair ? 'Thiếu tệp plugin. Cài lại để khôi phục tệp.' :
      issue ? 'Tệp đã thay đổi. Khi gỡ, Acloud giữ nguyên tệp này.' :
      remove ? 'Gỡ plugin sẽ xóa tệp WASM và giữ lại dữ liệu người chơi.' :
      needsEconomy ? 'AcloudEconomy sẽ được cài cùng AcloudShop.' :
      'Tệp sẽ được lưu vào thư mục plugins của máy chủ này.');
    $('message').textContent = note;
    $('upgrade-builtin').hidden = !upgrade || Boolean(blocked);
    $('accept').checked = false;
    const submit = $('change');
    submit.textContent = remove ? 'Gỡ cài đặt' : repair ? 'Cài lại' : 'Cài đặt';
    submit.className = remove ? 'danger' : 'primary';
    submit.disabled = Boolean(blocked) || upgrade;
    $('accept').onchange = () => { submit.disabled = !$('accept').checked || Boolean(blocked); };
    submit.onclick = () => {
      if (!editable || id !== selected() || submit.disabled) return;
      dialog.close();
      work(async () => {
        await plugins.changeBuiltin(id,p.id,remove ? 'remove' : 'install',upgrade);
        await refreshServer(id);
        await refresh();
        toast(remove ? 'Đã gỡ ' + p.name + '.' :
          'Đã cài ' + p.name + (needsEconomy ? ' và AcloudEconomy' : '') + ' vào thư mục plugins.');
      });
    };
    dialog.showModal();
  }
  $('folder').onclick = openFolder;
  async function refresh() {
    const id = selected(), ticket = ++version;
    try {
      const [result, features] = id ? await Promise.all([plugins.list(id),plugins.features(id)]) :
        [[],{installed:[],issues:{},bedrock:false}];
      if (id !== selected() || ticket !== version) return;
      rows.clear();
      items = result;
      builtins(id,features);
      $('list').replaceChildren(...items.map(render));
      controls(canChange);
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
  $('file').onchange = async () => {
    const file = $('file').files[0];
    $('file').value = '';
    if (!file) return;
    const id = selected();
    let builtin;
    await work(async () => {
      if (!/\.wasm$/i.test(file.name) || file.size > maxBytes) throw Error('Chọn tệp .wasm tối đa 1 MiB.');
      const bytes = new Uint8Array(await file.arrayBuffer());
      builtin = identifyBuiltin(bytes);
      if (!builtin) await review(bytes);
    });
    if (builtin && id === selected()) describe(builtin);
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
    $('builtin').close();
    $('folder').hidden = true;
    $('total').textContent = '';
    $('catalog').replaceChildren();
    $('list').replaceChildren();
    controls(false);
  } };
}
