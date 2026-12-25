import test from 'node:test';
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { promisify } from 'node:util';
import { find, slug, withLock } from '../src/dosya.mjs';
import { upload } from '../src/ac.mjs';
const run = promisify(execFile), PEN = path.resolve(import.meta.dirname, '../bin/pen.mjs'), tmp = () => mkdtempSync(path.join(os.tmpdir(), 'pen-'));
const size = (f) => { const b = readFileSync(f); return [b.readUInt32BE(16), b.readUInt32BE(20)]; };

test('ad ve klasör bulma', () => {
  assert.equal(slug('Şube Seçimi (İlk)'), 'sube-secimi-ilk'); const d = tmp(); assert.throws(() => find(undefined, d), /pen new/);
  for (const n of ['a', 'b']) { mkdirSync(path.join(d, 'design', n), { recursive: true }); writeFileSync(path.join(d, 'design', n, 'tasarim.mjs'), ''); }
  assert.throws(() => find(undefined, d), /hangi tasarım\? a, b/); assert.equal(find('b', d), path.join(d, 'design', 'b'));
});
test('kilit: ikinci iş bekler, ölmüş işin kilidi açılır', async () => {
  const d = tmp(), log = []; const job = (n) => withLock(d, async () => { log.push(`${n}+`); await new Promise((r) => setTimeout(r, 150)); log.push(`${n}-`); });
  await Promise.all([job('a'), job('b')]); assert.ok(['a+a-b+b-', 'b+b-a+a-'].includes(log.join('')), log.join(''));
  mkdirSync(path.join(d, '.pen-kilit')); writeFileSync(path.join(d, '.pen-kilit', 'pid'), '999999'); await withLock(d, async () => {}); assert.ok(!existsSync(path.join(d, '.pen-kilit')));
});
test('üç proje ve aynı projede iki komut aynı anda', async () => {
  const dirs = [tmp(), tmp(), tmp()];
  await Promise.all(dirs.map(async (cwd, i) => { await run(PEN, ['new', 'iş'], { cwd }); const f = path.join(cwd, 'design/is/tasarim.mjs'); writeFileSync(f, readFileSync(f, 'utf8').replace("ad: 'Ana ekran'", `ad: 'Ana ekran', w: ${300 + i}, h: 200`)); }));
  await Promise.all([...dirs, dirs[0]].map((cwd) => run(PEN, ['shot', '--scale', '1'], { cwd })));
  dirs.forEach((cwd, i) => { const out = path.join(cwd, 'design/is/cikti'); assert.deepEqual(readdirSync(out), ['ana-ekran.png']); assert.deepEqual(size(path.join(out, 'ana-ekran.png')), [300 + i, 200]); });
});
test('hatada çıkış kodu 1 ve anlaşılır satır', async () => {
  const cwd = tmp(); await run(PEN, ['new', 'x'], { cwd }); await assert.rejects(run(PEN, ['shot', 'x', 'Yok'], { cwd }), (e) => e.code === 1 && /ekran yok: "Yok". Olanlar: Ana ekran/.test(e.stderr));
});
test('yükleme var olan dosyanın üstüne yazmaz', async () => {
  const files = [], sent = []; const api = { json: async (m) => ({ 'get-profile': { defaultTeamId: 't' }, 'get-projects': [{ id: 'p', name: 'pen' }], 'get-project-files': [...files] })[m], call: async (m, form) => { sent.push(m); files.push({ id: `f${files.length + 1}`, name: form.get('name') }); return ''; } };
  const one = await upload(api, { name: 'A', bytes: { data: Buffer.from('1'), key: 'k1' } }), same = await upload(api, { name: 'A', bytes: { data: Buffer.from('2'), key: 'k1' }, state: one.state }), two = await upload(api, { name: 'A', bytes: { data: Buffer.from('3'), key: 'k2' }, state: one.state });
  assert.deepEqual([one.state.name, same.fresh, two.state.name, two.kept], ['A', false, 'A 2', 'A']); assert.deepEqual(sent, ['import-binfile', 'import-binfile']);
});
