// Penpot'un dosya kurucusu ve çizim motoru, sunucusuz. Google fontları bir kez indirilip saklanır.
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import * as penpot from '../engine/penpot.js';

const ENGINE = path.resolve(import.meta.dirname, '..', 'engine');
const FONTS = process.env.PEN_FONTS || path.join(os.homedir(), '.cache', 'pen-cli', 'fonts');
const bytes = (b) => b.buffer.slice(b.byteOffset, b.byteOffset + b.byteLength);

const pending = new Map();
export function loadFont({ url, file }) {
  if (file) return bytes(readFileSync(path.join(ENGINE, 'fonts', file)));
  if (!pending.has(url)) pending.set(url, fetchFont(url));
  return pending.get(url);
}
async function fetchFont(url) {
  const f = path.join(FONTS, `${createHash('sha1').update(url).digest('hex')}.ttf`);
  if (existsSync(f)) return bytes(readFileSync(f));
  const r = await fetch(url).catch((e) => { throw new Error(`font indirilemedi (internet yok mu?): ${url} · ${e.message}`); });
  if (!r.ok) throw new Error(`font indirilemedi: ${url} · HTTP ${r.status}`);
  const b = Buffer.from(await r.arrayBuffer());
  mkdirSync(FONTS, { recursive: true });
  writeFileSync(`${f}.${process.pid}`, b);
  renameSync(`${f}.${process.pid}`, f);
  return bytes(b);
}

let ready;
const engine = () => (ready ??= penpot.initRenderer(ENGINE));

export const { createBuildContext, shapeTree, motions, fontInfo } = penpot;
export async function render(context, opts = {}) { await engine(); return penpot.render(context, { loadFont, ...opts }); }
export async function measureText(context, opts = {}) { await engine(); return penpot.measureText(context, { loadFont, ...opts }); }
// Satır konumları dosyaya yazılır; yoksa Penpot'un izleyicisi, dosya editörde açılana kadar yazıyı kendince kırar
export async function exportAsBytes(context) { await engine(); await penpot.layoutTexts(context, { loadFont }); return penpot.exportAsBytes(context); }
