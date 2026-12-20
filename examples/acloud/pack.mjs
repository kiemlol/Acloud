// Append the Acloud manifest custom section to an existing WebAssembly module.
import { readFile, writeFile } from 'node:fs/promises';
import { compilePlugin } from '../../web/plugin-api.js';

function length(n) {
  const bytes = [];
  do { bytes.push((n & 127) | (n > 127 ? 128 : 0)); n >>>= 7; } while (n);
  return Buffer.from(bytes);
}
const [input, json, output] = process.argv.slice(2);
if (!output) throw Error('Usage: node pack.mjs input.wasm manifest.json output.wasm');
const name = Buffer.from('acloud');
const manifest = JSON.parse(await readFile(json, 'utf8'));
const section = Buffer.concat([length(name.length), name, Buffer.from(JSON.stringify(manifest))]);
const packed = Buffer.concat([await readFile(input), Buffer.of(0), length(section.length), section]);
await compilePlugin(packed);
await writeFile(output, packed);
