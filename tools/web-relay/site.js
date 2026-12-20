// Build an isolated site directory without changing the local quick launcher.
import { copyFileSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const source = new URL('../../web/', import.meta.url);
const site = new URL('./site/', import.meta.url);
mkdirSync(site, { recursive: true });
for (const file of readdirSync(source)) {
  if (/^[a-z0-9-]+\.(js|wasm|css)$/.test(file) || ['login.html', 'LICENSE', 'NOTICE', 'THIRD-PARTY-LICENSES'].includes(file)) {
    copyFileSync(new URL(file, source), new URL(file, site));
  }
}
const html = readFileSync(new URL('index.html', source), 'utf8');
if (!html.includes('<head>')) throw new Error('Missing HTML head');
writeFileSync(new URL('index.html', site), html.replace('<head>',
  '<head>\n  <meta name="soulshale-relay" content="platform">'));
console.log('WEB_ROOT=' + fileURLToPath(site));
