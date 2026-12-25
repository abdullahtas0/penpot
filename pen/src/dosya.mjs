// Tasarım klasörü: design/<ad>/tasarim.mjs kaynak, design/<ad>/cikti/ üretilen. Kilit ve bölünmeyen yazma burada.
import { existsSync, mkdirSync, readFileSync, readdirSync, renameSync, rmSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { createDesign, place, build } from './cizim.mjs';

export const slug = (s) => s.toLowerCase().replace(/ı/g, 'i').normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'adsiz';

export function find(name, cwd = process.cwd()) {
  const has = (d) => existsSync(path.join(d, 'tasarim.mjs')), root = path.join(cwd, 'design');
  const list = existsSync(root) ? readdirSync(root).filter((n) => has(path.join(root, n))) : [];
  if (name) { for (const d of [path.resolve(cwd, name), path.join(root, name)]) if (has(d)) return d; throw new Error(`tasarım yok: "${name}". ${list.length ? `Olanlar: ${list.join(', ')}` : 'Önce: pen new <ad>'}`); }
  if (has(cwd)) return cwd;
  if (list.length === 1) return path.join(root, list[0]);
  throw new Error(list.length ? `hangi tasarım? ${list.join(', ')}` : 'tasarım yok. Önce: pen new <ad>');
}

export function write(file, data) {
  mkdirSync(path.dirname(file), { recursive: true });
  const tmp = `${file}.${process.pid}.tmp`; writeFileSync(tmp, data); renameSync(tmp, file); return file;
}

const alive = (pid) => { try { process.kill(pid, 0); return true; } catch (e) { return e.code === 'EPERM'; } };
export async function withLock(dir, fn, { wait = 120000 } = {}) {
  const lock = path.join(dir, '.pen-kilit'), mine = path.join(lock, 'pid'), start = Date.now();
  mkdirSync(dir, { recursive: true });
  for (;;) {
    try { mkdirSync(lock); writeFileSync(mine, String(process.pid)); break; } catch (e) { if (e.code !== 'EEXIST') throw e; }
    let pid = 0, age = 0; try { age = Date.now() - statSync(lock).mtimeMs; pid = Number(readFileSync(mine, 'utf8')); } catch { /* yeni alınıyor ya da bırakılıyor */ }
    if (pid ? !alive(pid) : age > 5000) { rmSync(lock, { recursive: true, force: true }); continue; }
    if (Date.now() - start > wait) throw new Error(`tasarım başka bir komutta (pid ${pid}), ${wait / 1000} sn beklendi`);
    await new Promise((r) => setTimeout(r, 100));
  }
  try { return await fn(); } finally { rmSync(lock, { recursive: true, force: true }); }
}

export async function load(dir) {
  const mod = await import(pathToFileURL(path.join(dir, 'tasarim.mjs')).href);
  if (typeof mod.default !== 'function') throw new Error('tasarim.mjs bir fonksiyon vermeli: export default (p) => { … }');
  const d = createDesign({ dir }); await mod.default(d.api);
  await place(d); build(d); return d;
}

export function pick(d, name) {
  if (!name) return d.screens;
  const s = d.screens.filter((x) => x.name === name || slug(x.name) === slug(name));
  if (!s.length) throw new Error(`ekran yok: "${name}". Olanlar: ${d.screens.map((x) => x.name).join(', ')}`);
  return s;
}
