// pen open: Penpot'u açar, dosyayı yükler, adresini açar. Penpot'ta elle değişmiş dosyaya dokunmaz: hep yeni dosya açar.
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, readFileSync, statSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import * as motor from './motor.mjs';
import { load, withLock, write } from './dosya.mjs';

const TOKEN = process.env.PEN_TOKEN_FILE || path.join(os.homedir(), '.config', 'pen-cli', 'token');
const KIT = process.env.PEN_PENPOT || 'penpot'; // Penpot'u işler arasında paylaşarak açıp kapatan komut: up|down --job <ad>
const PROJECT = 'pen';

export async function saveToken(text) {
  if (!text.trim()) throw new Error('boş anahtar');
  const { chmodSync, mkdirSync, writeFileSync } = await import('node:fs');
  mkdirSync(path.dirname(TOKEN), { recursive: true }); writeFileSync(TOKEN, `${text.trim()}\n`, { mode: 0o600 }); chmodSync(TOKEN, 0o600);
}
function token() {
  if (!existsSync(TOKEN)) return null;
  if (statSync(TOKEN).mode & 0o077) throw new Error(`${TOKEN} başkalarına açık; chmod 600 yap`);
  return readFileSync(TOKEN, 'utf8').trim();
}

export function client(base, key) {
  const call = async (method, body) => {
    const form = body instanceof FormData;
    const r = await fetch(`${base}/api/main/methods/${method}`, { method: 'POST', body: form ? body : JSON.stringify(body), headers: { authorization: `Token ${key}`, accept: 'application/json', ...(form ? {} : { 'content-type': 'application/json' }) }, signal: AbortSignal.timeout(120000) });
    const text = await r.text();
    if (r.status === 401 || r.status === 403) throw new Error('Penpot anahtarı kabul etmedi; yenisini al: pen login');
    if (!r.ok) throw new Error(`${method}: HTTP ${r.status} ${text.slice(0, 200)}`);
    return text;
  };
  const json = async (m, b) => JSON.parse(await call(m, b));
  return { call, json };
}

// Yüklenmiş dosyanın Penpot'taki hâli; silinmişse null
export async function upload({ json, call }, { name, bytes, state }) {
  const { defaultTeamId: teamId } = await json('get-profile', {});
  const projects = await json('get-projects', { teamId });
  const project = projects.find((p) => p.name === PROJECT) ?? await json('create-project', { teamId, name: PROJECT });
  const files = await json('get-project-files', { projectId: project.id });
  const hash = createHash('sha256').update(bytes.key).digest('hex'), old = files.find((f) => f.id === state?.fileId);
  if (old && state.hash === hash) return { teamId, state, fresh: false };
  // S1: var olan dosyanın üstüne yazılmaz, yeni sürüm yanına açılır
  const taken = new Set(files.map((f) => f.name)); let title = name; for (let i = 2; taken.has(title); i++) title = `${name} ${i}`;
  const form = new FormData(); form.set('name', title); form.set('project-id', project.id); form.set('file', new Blob([bytes.data], { type: 'application/zip' }), 'pen.penpot');
  const reply = await call('import-binfile', form);
  if (/event:\s*error/.test(reply)) throw new Error(`Penpot dosyayı almadı: ${reply.slice(-300)}`);
  const file = (await json('get-project-files', { projectId: project.id })).find((f) => !files.some((x) => x.id === f.id));
  if (!file) throw new Error('Penpot dosyayı aldı ama listede görünmüyor');
  return { teamId, state: { fileId: file.id, name: title, hash }, fresh: true, kept: old?.name };
}

export async function open(dir, { base = process.env.PEN_BASE, browser = true } = {}) {
  const job = `pen-${path.basename(dir)}`, show = (target) => browser && process.platform === 'darwin' && spawnSync('open', target);
  const file = path.join(dir, 'cikti', `${path.basename(dir)}.penpot`), note = path.join(dir, 'cikti', 'penpot.json');
  const d = await withLock(dir, async () => { const x = await load(dir); write(file, await motor.exportAsBytes(x.context)); return x; });
  if (!base) {
    const r = spawnSync(KIT, ['up', '--job', job], { encoding: 'utf8' });
    if (r.status !== 0) throw new Error(`Penpot açılamadı: ${(r.stderr || r.stdout || r.error?.message || '').trim()}`);
    base = /https?:\/\/\S+/.exec(r.stdout)?.[0]; console.log(r.stdout.trim());
  }
  const key = token();
  if (!key) {
    show([base]); show(['-R', file]);
    console.log(`Dosya hazır: ${file}\nPenpot'ta bir projede ⋯ > "Penpot dosyalarını içe aktar" ile seç. Bunu kendiliğinden yapması için bir kez: pen login`);
  } else {
    // .penpot baytları her üretimde değişir (kimlik, saat); aynılık kaynaktan ve resimlerden bakılır
    const kaynak = [readFileSync(path.join(dir, 'tasarim.mjs')), ...d.screens.flatMap(function all(n) { return [n, ...(n.children || []).flatMap(all)]; }).filter((n) => n.file).map((n) => readFileSync(n.file))];
    const old = existsSync(note) ? JSON.parse(readFileSync(note, 'utf8')) : {};
    const r = await upload(client(base, key), { name: d.name, bytes: { data: readFileSync(file), key: Buffer.concat(kaynak) }, state: old[base] });
    write(note, `${JSON.stringify({ ...old, [base]: r.state }, null, 1)}\n`);
    const url = `${base}/#/workspace?team-id=${r.teamId}&file-id=${r.state.fileId}`;
    console.log(`${r.fresh ? `yüklendi: "${r.state.name}"${r.kept ? ` (önceki "${r.kept}" olduğu gibi duruyor)` : ''}` : `değişiklik yok: "${r.state.name}"`}\n${url}`); show([url]);
  }
  console.log(`Bitince: ${KIT} down --job ${job}`);
}
