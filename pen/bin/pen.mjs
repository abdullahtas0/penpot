#!/usr/bin/env node
// pen: Penpot açılmadan çizim. Yardım: pen help
import { existsSync, readFileSync, readdirSync, rmSync } from 'node:fs';
import path from 'node:path';
import { parseArgs } from 'node:util';

const HELP = `pen: Penpot dosyasını koddan çizer, PNG'sini Penpot açmadan çıkarır.

  pen new <ad>                 design/<ad>/tasarim.mjs oluşturur
  pen build [ad]               cikti/<ad>.penpot
  pen shot [ad] [ekran]        cikti/<ekran>.png  (--scale 2, --type png|jpeg|webp|svg|pdf)
                               --sheet <dosya.png>: ekranları gri zeminde yan yana tek görsel yapar
  pen tree [ad] [ekran]        cikti/<ekran>.json: ölçü, renk, yazı ağacı
  pen motion [ad] [ekran]      cikti/hareket.json ve her hareket için kare şeridi (--frames 6)
  pen all [ad]                 build + shot + tree + motion
  pen open [ad]                Penpot'u açar, dosyayı yükler, adresini yazar
  pen login                    Penpot erişim anahtarını bir kez kaydeder (pen open kendiliğinden yüklesin diye)
  --out <klasör>               çıktıyı cikti/ yerine oraya yazar
  pen guide                    tasarim.mjs nasıl yazılır`;
const { values: o, positionals: a } = parseArgs({ allowPositionals: true, options: { scale: { type: 'string' }, type: { type: 'string' }, frames: { type: 'string' }, out: { type: 'string' }, sheet: { type: 'string' }, help: { type: 'boolean', short: 'h' } } });
const [cmd = 'help', name, screenName] = a, ROOT = path.resolve(import.meta.dirname, '..');

const commands = {
  help: () => console.log(HELP),
  guide: () => console.log(readFileSync(path.join(ROOT, 'KILAVUZ.md'), 'utf8')),
  async new() {
    const { slug, write } = await import('../src/dosya.mjs');
    if (!name) throw new Error('ad gerekli: pen new <ad>');
    const f = path.resolve('design', slug(name), 'tasarim.mjs'); if (existsSync(f)) throw new Error(`zaten var: ${f}`);
    write(f, readFileSync(path.join(ROOT, 'src', 'ornek.mjs'), 'utf8').replace('Yeni tasarım', () => name.replace(/['\\]/g, ''))); console.log(f);
  },
  async open() { const { open } = await import('../src/ac.mjs'); const { find } = await import('../src/dosya.mjs'); await open(find(name)); },
  async login() {
    const { saveToken } = await import('../src/ac.mjs'), { createInterface } = await import('node:readline');
    if (process.stdin.isTTY) process.stdout.write("Penpot > Hesabın > Erişim anahtarları'ndan aldığın anahtarı yapıştır (görünmez): ");
    const rl = createInterface({ input: process.stdin, output: process.stdin.isTTY ? process.stdout : undefined, terminal: process.stdin.isTTY }); rl._writeToOutput = () => {};
    const text = await new Promise((ok) => rl.once('line', ok).once('close', () => ok(''))); rl.close(); await saveToken(text); console.log('\nkaydedildi');
  },
};
for (const c of ['build', 'shot', 'tree', 'motion', 'all']) commands[c] = () => produce(c);

async function produce(what) {
  const { find, load, pick, slug, withLock, write } = await import('../src/dosya.mjs'), motor = await import('../src/motor.mjs');
  // `pen shot <ekran>` da olur: tek tasarım varsa ilk ad ekran sayılır
  let dir, want = screenName; try { dir = find(name); } catch (e) { if (screenName || !name) throw e; try { dir = find(); } catch { throw e; } want = name; }
  const out = o.out ? path.resolve(o.out) : path.join(dir, 'cikti'), did = (w) => what === w || what === 'all', scale = Number(o.scale || 2), type = o.type || 'png';
  if (!(scale > 0 && scale <= 4)) throw new Error('--scale 0-4 arası olmalı');
  await withLock(dir, async () => {
    const d = await load(dir), screens = pick(d, want), say = (f) => console.log(path.relative(process.cwd(), f));
    if (did('build')) say(write(path.join(out, `${path.basename(dir)}.penpot`), await motor.exportAsBytes(d.context)));
    if (what === 'shot' && o.sheet) {
      const { sheet } = await import('../src/pafta.mjs'), k = Math.min(scale, 2), rs = await motor.render(d.context, { scale: k, pageId: d.pageId, ids: screens.map((s) => s.id) });
      say(write(path.resolve(o.sheet), await sheet(rs.map((r, i) => ({ bytes: r.bytes, label: r.name, w: screens[i].w, h: screens[i].h })), k)));
    } else if (did('shot')) for (const r of await motor.render(d.context, { scale, type, pageId: d.pageId, ids: screens.map((s) => s.id) })) say(write(path.join(out, `${slug(r.name)}.${type}`), r.bytes));
    if (did('tree')) { const { tree } = await import('../src/agac.mjs'); for (const s of screens) say(write(path.join(out, `${slug(s.name)}.json`), `${JSON.stringify(tree(d, s), null, 1)}\n`)); }
    if (did('motion')) {
      const { strip } = await import('../src/hareket.mjs'), inside = (n, id) => n.id === id || (n.children || []).some((c) => inside(c, id));
      // sıra kaynaktaki gibidir; eski şeritler silinir ki bayat görsele bakılmasın
      const rank = new Map(); (function walk(ns) { for (const n of ns) { rank.set(n.id, rank.size); walk(n.children || []); } })(d.screens);
      const list = motor.motions(d.context, { pageId: d.pageId }).map((m) => ({ ...m, screen: d.screens.find((s) => inside(s, m.shapeId)) })).filter((m) => screens.includes(m.screen)).sort((x, y) => rank.get(x.shapeId) - rank.get(y.shapeId));
      if (existsSync(out)) for (const f of readdirSync(out)) if (/^hareket-\d+-.*\.png$/.test(f)) rmSync(path.join(out, f));
      if (what === 'motion' && !list.length) console.log('bu tasarımda hareket yok');
      if (list.length) say(write(path.join(out, 'hareket.json'), `${JSON.stringify(list.map((m) => ({ ...m, screen: m.screen.name })), null, 1)}\n`));
      for (const [i, m] of list.entries()) {
        if (m.marquee || m.targets.some((t) => t.split)) console.log(`NOT hareket ${i + 1} (${m.shapeName}): ${m.marquee ? 'kayan şerit' : 'kelime kelime yazı'} şeritte görünmez, Penpot'ta oynat`);
        if (!m.marquee) say(write(path.join(out, `hareket-${i + 1}-${slug(m.screen.name)}-${m.trigger}.png`), await strip(d, m, m.screen, { frames: Math.min(12, Math.max(2, Number(o.frames || 6))) })));
      }
    }
    for (const w of d.warnings.filter((x) => screens.some((s) => x.startsWith(`${s.name} >`) || x.startsWith(`${s.name}:`)))) console.log(`UYARI ${w}`);
  });
}

if (o.help) commands.help();
else if (!commands[cmd]) { console.error(`bilinmeyen komut: ${cmd}\n\n${HELP}`); process.exit(5); }
else try { await commands[cmd](); } catch (e) { console.error(`HATA: ${e.message}`); if (process.env.PEN_DEBUG) console.error(e.cause?.stack ?? e.stack); process.exit(1); }
