// A read-only browser for one server. Names and contents are untrusted text.
import { files } from './runtime.js';

const $ = id => document.getElementById(id);
const collator = new Intl.Collator('vi', { numeric:true, sensitivity:'base' });
const pageSize = 50;

function element(tag, text, className) {
  const node = document.createElement(tag);
  node.textContent = text;
  if (className) node.className = className;
  return node;
}

function explanation(error) {
  if (error.code === 'busy') return 'Máy chủ đang mở ở tab khác. Hãy xem tệp trong tab đó.';
  if (error.code === 'missing') return error.message;
  return 'Không đọc được dữ liệu. Hãy làm mới thư mục.';
}

export function fileBrowser(size, icon) {
  const path = $('file-path');
  const list = $('file-list');
  const search = $('file-search');
  const order = $('file-order');
  const viewer = $('file-view');
  const download = $('file-download');
  let server, entries, parts = [], page = 0;
  let navigation = 0, rendering = 0, preview = 0;

  function closePreview() {
    preview++;
    if (viewer.open) viewer.close();
    download.onclick = null;
    download.hidden = true;
    $('file-text').textContent = '';
    $('file-text').hidden = true;
  }
  viewer.onclose = () => { if (!viewer.open) closePreview(); };

  async function inspect(name) {
    const ticket = ++preview;
    const target = [...parts, name];
    $('file-name').textContent = name;
    $('file-meta').textContent = '';
    $('file-message').textContent = 'Đang đọc tệp…';
    viewer.showModal();
    try {
      const info = await files.inspect(server, target);
      if (ticket !== preview || !viewer.open) return;
      $('file-meta').textContent = size(info.size) + (info.mtimeMs ? ' · ' + new Date(info.mtimeMs).toLocaleString('vi-VN') : '');
      const content = $('file-text');
      let message = 'Chưa hỗ trợ xem trước định dạng này.';
      if (/\.jar$/i.test(name)) message = 'Bản trình duyệt chưa hỗ trợ chạy plugin Java (.jar).';
      if (info.protected) message = 'Tệp chứa khóa riêng. Nội dung và chức năng tải xuống đã được ẩn.';
      if (info.text !== undefined) {
        message = info.truncated ? 'Chỉ hiển thị 128 KiB đầu tiên.' : info.text ? '' : 'Tệp trống.';
        content.textContent = info.text;
        content.hidden = !info.text;
        content.scrollTop = 0;
      }
      $('file-message').textContent = message;
      if (info.file) {
        download.hidden = false;
        download.onclick = () => {
          const link = document.createElement('a');
          link.download = name;
          link.href = URL.createObjectURL(new Blob([info.file], {type:'application/octet-stream'}));
          link.click();
          setTimeout(() => URL.revokeObjectURL(link.href), 60000);
        };
      }
    } catch (error) {
      if (ticket === preview) $('file-message').textContent = explanation(error);
    }
  }

  function breadcrumbs() {
    path.replaceChildren();
    ['Thư mục gốc', ...parts].forEach((name, index) => {
      if (index) path.append(icon('right'));
      const button = element('button', name);
      button.title = name;
      if (index === parts.length) button.setAttribute('aria-current','location');
      button.onclick = () => open(parts.slice(0,index));
      path.append(button);
    });
    path.scrollLeft = path.scrollWidth;
  }

  async function render() {
    if (!entries) return;
    const ticket = ++rendering;
    const term = search.value.trim().toLowerCase();
    const visible = entries.filter(entry => entry.name.toLowerCase().includes(term));
    const pages = Math.ceil(visible.length / pageSize);
    page = Math.max(0, Math.min(page, pages - 1));
    const dirs = visible.filter(entry => entry.type === 'dir').length;
    $('file-count').textContent = dirs + ' thư mục · ' + (visible.length - dirs) + ' tệp';
    $('file-pages').hidden = pages < 2;
    $('file-prev').disabled = !page;
    $('file-next').disabled = page + 1 >= pages;
    $('file-page').textContent = (page + 1) + ' / ' + pages;
    $('file-empty').textContent = visible.length ? '' : term ? 'Không tìm thấy kết quả.'
      : parts.length === 1 && parts[0] === 'plugins' ? 'Thư mục trống. Bản trình duyệt chưa hỗ trợ chạy plugin Java (.jar).'
      : parts.length ? 'Thư mục trống.' : 'Chưa có tệp. Hãy khởi động máy chủ lần đầu hoặc nhập bản sao lưu.';
    list.replaceChildren();
    const sizes = [], names = [];
    for (const {name,type} of visible.slice(page * pageSize, (page + 1) * pageSize)) {
      const folder = type === 'dir';
      const button = element('button', '', folder ? 'file-row directory' : 'file-row');
      const label = element('bdi', name);
      label.title = name;
      const meta = element('span', folder ? 'Thư mục' : '…');
      if (!folder) { names.push(name); sizes.push(meta); }
      button.append(icon(folder ? 'folder' : 'document'), label, meta, icon('right'));
      button.onclick = () => folder ? open([...parts, name]) : inspect(name);
      list.append(button);
    }
    if (!names.length) return;
    const bytes = await files.sizes(server, parts, names).catch(() => []);
    if (rendering === ticket) sizes.forEach((node,i) => {
      node.textContent = bytes[i] == null ? '—' : size(bytes[i]);
    });
  }
  function sort() {
    const direction = order.value === 'asc' ? 1 : -1;
    entries?.sort((a,b) => a.type === b.type ? direction * collator.compare(a.name,b.name) : a.type === 'dir' ? -1 : 1);
    render();
  }
  async function open(next, preserve = false) {
    const ticket = ++navigation;
    rendering++;
    closePreview();
    parts = next;
    entries = null;
    list.replaceChildren();
    if (!preserve) {
      search.value = '';
      page = 0;
    }
    $('file-pages').hidden = true;
    $('file-count').textContent = '';
    breadcrumbs();
    $('file-empty').textContent = server ? 'Đang đọc thư mục…' : 'Chưa có máy chủ.';
    if (!server) return;
    try {
      const children = await files.list(server, parts);
      if (navigation !== ticket) return;
      entries = children;
      sort();
    } catch (error) {
      if (navigation === ticket) $('file-empty').textContent = explanation(error);
    }
  }
  search.oninput = () => { page = 0; render(); };
  order.onchange = () => { page = 0; sort(); };
  $('file-refresh').onclick = () => open(parts, true);
  for (const [id, step] of [['file-prev',-1],['file-next',1]]) {
    $(id).onclick = () => { page += step; render(); window.scrollTo(0,0); };
  }
  return {
    show(id, path = []) { server = id; open(path); },
    hide() {
      navigation++;
      rendering++;
      closePreview();
      server = entries = null;
      list.replaceChildren();
      path.replaceChildren();
      search.value = '';
    },
  };
}
