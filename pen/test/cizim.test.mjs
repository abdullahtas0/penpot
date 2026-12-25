import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createDesign, place, build, color } from '../src/cizim.mjs';
import { tree } from '../src/agac.mjs';
import * as motor from '../src/motor.mjs';

const make = async (fn) => { const d = createDesign({ dir: os.tmpdir() }); fn(d.api); await place(d); build(d); return d; };
const shapes = (d) => Object.values(motor.shapeTree(d.context, { pageId: d.pageId }));
const named = (d, n) => shapes(d).filter((s) => s.name === n);

test('renkler', () => {
  assert.deepEqual(color('#FA0'), { color: '#ffaa00', opacity: 1 }); assert.deepEqual(color('#00000080'), { color: '#000000', opacity: 0.502 }); assert.deepEqual(color('rgba(255, 0, 0, .5)'), { color: '#ff0000', opacity: 0.5 }); assert.throws(() => color('kırmızı'), /okunamadı/);
});
test('hatalar yeri ve çareyi söyler', async () => {
  await assert.rejects(make((p) => p.ekran({ ad: 'A', gapp: 3 })), /ekran\("A"\).*"gapp"/);
  await assert.rejects(make((p) => p.ekran({ ad: 'A' }, p.yazi('x', { font: 'Yokboyle' }))), /font bulunamadı/);
  await assert.rejects(make((p) => p.ekran({ ad: 'A' }, p.yazi('x', { font: 'Pacifico', weight: 700 }))), /Olanlar: 400/);
  await assert.rejects(make((p) => p.ekran({ ad: 'A' }, p.sutun({ ad: 'Kart', fill: '$yok.renk' }))), /A > Kart: değişken yok/);
  await assert.rejects(make((p) => p.ekran({ ad: 'A' }, 'düz yazı')), /yazi\(\)/);
  await assert.rejects(make((p) => { const a = p.kutu({ w: 1, h: 1 }); p.ekran({ ad: 'A' }, a, a); }), /iki yerde/);
});
test('taşan ve üst üste binen yazı uyarı olur, düzgün ekran sessizdir', async () => {
  const d = await make((p) => { p.ekran({ ad: 'İyi', pad: 20 }, p.yazi('Sığan yazı')); p.ekran({ ad: 'Kötü', h: 100, yon: 'serbest' }, p.yazi('Bir', { x: 10, y: 10, size: 30 }), p.yazi('İki', { x: 20, y: 20, size: 30 }), p.yazi('Alt', { x: 0, y: 95 })); });
  assert.equal(d.warnings.filter((w) => w.startsWith('İyi')).length, 0); assert.equal(d.warnings.filter((w) => /üst üste/.test(w)).length, 1); assert.equal(d.warnings.filter((w) => /alttan/.test(w)).length, 1);
});
test('bileşen: aslı ayrı sayfada, kopyalar ona bağlı, farkları işaretli', async () => {
  const d = await make((p) => { const B = p.bilesen('Düğme', (t) => p.satir({ pad: 10, fill: '#111' }, p.yazi(t, { ad: 'Etiket', color: '#FFF' }))); p.ekran({ ad: 'A' }, B('Bir'), B('İki')); });
  const [a, b] = named(d, 'Düğme'); assert.equal(a.componentId, b.componentId); assert.ok(a.componentRoot && a.shapeRef && a.shapeRef === b.shapeRef && !a.mainInstance);
  // ağacın sırası belirsiz: yazısından bulunur
  const [t1, t2] = ['Bir', 'İki'].map((x) => named(d, 'Etiket').find((s) => JSON.stringify(s.content).includes(`"${x}"`))); assert.equal(t1.shapeRef, t2.shapeRef); assert.deepEqual([t1.touched ?? [], t2.touched.includes('content-group')], [[], true]);
});
test('değişken değeri çözülür ve bağlı kalır; esnek sıra Penpot düzeninde yazılır', async () => {
  const d = await make((p) => { p.degisken({ renk: { ana: '#1F6F5C' }, ara: 12 }); p.ekran({ ad: 'A', fill: '$renk.ana', gap: '$ara' }, p.kutu({ ad: 'bir', h: 10 }), p.kutu({ ad: 'iki', h: 10 })); });
  const [s] = named(d, 'A'); assert.equal(s.fills[0].fillColor, '#1f6f5c'); assert.equal(s.appliedTokens.fill, 'renk.ana'); assert.equal(s.appliedTokens.rowGap, 'ara');
  assert.deepEqual(s.shapes, [named(d, 'iki')[0].id, named(d, 'bir')[0].id]); assert.deepEqual(tree(d, d.screens[0]).children.map((c) => [c.name, c.y]), [['bir', 0], ['iki', 22]]);
});
test('dönüş: çocuk ebeveynle birlikte döner', async () => {
  const d = await make((p) => p.ekran({ ad: 'A', yon: 'serbest' }, p.kutu({ x: 100, y: 100, w: 100, h: 100, rotate: 90 }, p.kutu({ ad: 'iç', x: 0, y: 0, w: 20, h: 20 }))));
  const [s] = named(d, 'iç'); assert.deepEqual([Math.round(s.x), Math.round(s.y), Math.round(s.rotation)], [180, 100, 90]);
});
test('hareket: yay, hedefler ve bir anın görüntüsü', async () => {
  const d = await make((p) => { const k = p.kutu({ ad: 'kart', x: 10, y: 10, w: 20, h: 20, fill: '#F00' }); p.ekran({ ad: 'A', w: 40, h: 40, yon: 'serbest', hareket: { trigger: 'appear', from: { opacity: 0 }, easing: { spring: 0.3 }, duration: 400, targets: [k] } }, k); });
  const [m] = motor.motions(d.context, { pageId: d.pageId }); assert.equal(m.targets[0].name, 'kart'); assert.match(m.cssEasing, /^linear\(/); assert.ok(m.playDuration > 400);
  const at = async (ms) => (await motor.render(d.context, { pageId: d.pageId, motion: { id: m.id, ms } }))[0].bytes.length; assert.ok(await at(0) < await at(m.totalDuration));
  await assert.rejects(make((p) => p.ekran({ ad: 'A', hareket: { trigger: 'scroll', easing: { spring: 0.2 }, to: { y: 5 } } })), /kaydırma/);
});
test('SVG yolu istenmeyen çizgi almaz', async () => {
  const d = await make((p) => p.ekran({ ad: 'A', align: 'center' }, p.svg('<svg viewBox="0 0 10 10"><path id="dolu" d="M0 0L9 9L0 9Z"/></svg>', { w: 10 }), p.yazi('orta', { ad: 'orta' })));
  assert.deepEqual(named(d, 'dolu')[0].strokes ?? [], []); const [t] = named(d, 'orta'); assert.equal(t.content.children[0].children[0].textAlign, 'center');
});
test('dizilimde sonraki öğe öncekinin üstüne boyanır', async () => {
  // Alttaki kutu, üsttekinin gölgesini örter: gölgeli ve gölgesiz çizimde aynı renktir
  const alt = async (shadow) => { const d = await make((p) => p.ekran({ ad: 'A', w: 60, h: 80, pad: 10 }, p.kutu({ h: 30, fill: '#0A0', shadow }), p.kutu({ ad: 'alt', h: 30, fill: '#FF0' }))); return (await motor.render(d.context, { pageId: d.pageId, ids: [named(d, 'alt')[0].id] }))[0].bytes; };
  assert.ok(Buffer.from(await alt({ y: 6, blur: 4, color: '#000' })).equals(Buffer.from(await alt())));
});
test('dizilimde serbest konumlu son öğe en üsttedir', async () => {
  const d = await make((p) => p.ekran({ ad: 'A' }, p.kutu({ ad: 'bir', h: 10 }), p.kutu({ ad: 'rozet', w: 5, h: 5, x: 0, y: 0 })));
  assert.deepEqual(named(d, 'A')[0].shapes, [named(d, 'rozet')[0].id, named(d, 'bir')[0].id]);
});
