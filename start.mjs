// Local launcher for the prebuilt Soulshale web bundle. No npm dependencies.
import { createServer } from 'node:http';
import { createReadStream, readdirSync } from 'node:fs';
import { extname } from 'node:path';

const base = new URL('./web/', import.meta.url);
const types = { '.html': 'text/html; charset=utf-8', '.css': 'text/css', '.js': 'text/javascript', '.wasm': 'application/wasm' };
const files = new Map(readdirSync(base, { withFileTypes: true })
  .filter(f => f.isFile() && types[extname(f.name)])
  .map(f => ['/' + f.name, f.name]));
const host = '127.0.0.1:3000';
const server = createServer((req, res) => {
  if (req.headers.host !== host || !['GET', 'HEAD'].includes(req.method)) {
    return res.writeHead(403).end();
  }
  const path = req.url.split('?')[0];
  const file = files.get(path === '/' ? '/index.html' : path);
  if (!file) return res.writeHead(404).end();
  if (file === 'index.html' && req.url.includes('?')) {
    return res.writeHead(302, { Location: '/' }).end();
  }
  res.writeHead(200, {
    'Content-Type': types[extname(file)],
    'Cross-Origin-Opener-Policy': 'same-origin',
    'Cross-Origin-Embedder-Policy': 'require-corp',
    'Cache-Control': 'no-cache',
    'X-Frame-Options': 'DENY',
  });
  if (req.method === 'HEAD') return res.end();
  createReadStream(new URL(file, base)).on('error', () => res.destroy()).pipe(res);
});
server.on('error', (err) => {
  console.error(err.code === 'EADDRINUSE' ? 'Cổng 3000 đang được sử dụng. Hãy kiểm tra xem bạn đã mở Soulshale chưa.' : err.message);
  process.exitCode = 1;
});
server.listen(3000, '127.0.0.1', () => {
  console.log('Mở Chrome hoặc Edge tại http://' + host + '/');
  console.log('Giữ cửa sổ này và tab trình duyệt mở. Bấm Stop trên trang trước khi nhấn Ctrl+C ở đây.');
});
