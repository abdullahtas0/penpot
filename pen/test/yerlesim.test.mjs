import test from 'node:test';
import assert from 'node:assert/strict';
import { layout } from '../src/yerlesim.mjs';
// Her harf 10 px, satır 20 px
const measure = (n, w) => { const full = n.text.length * 10; return w === null ? { width: full, height: 20 } : { width: w, height: Math.ceil(full / w) * 20 }; };
const node = (kind, p, ...children) => ({ kind, p, children: children.length || kind !== 'kutu' ? children : undefined, pad: p.pad ?? [0, 0, 0, 0], gap: p.gap ?? 0, rowGap: p.rowGap ?? p.gap ?? 0 });
const text = (t, p = {}) => ({ kind: 'yazi', p, text: t });
const box = (n) => [n.x, n.y, n.w, n.h];

test('sütun: çocuk genişliği dolar, kalan boşluğu fill alır', () => {
  const a = text('abc'), fill = node('sutun', { h: 'fill' }), b = node('kutu', { h: 50 }), r = node('sutun', { w: 200, h: 400, pad: [10, 20, 30, 20], gap: 10 }, a, fill, b);
  layout(r, measure);
  assert.deepEqual([a, fill, b].map(box), [[20, 10, 160, 20], [20, 40, 160, 270], [20, 320, 160, 50]]);
});
test('satır: iki uca yaslama ve dikey ortalama', () => {
  const a = text('ab'), b = node('kutu', { w: 40, h: 40 }), r = node('satir', { w: 200, justify: 'between' }, a, b);
  layout(r, measure);
  assert.deepEqual([a, b].map(box), [[0, 10, 20, 20], [160, 0, 40, 40]]); assert.equal(r.h, 40);
});
test('satır: sığmayan yazı daralır ve satır atlar', () => {
  const a = text('a'.repeat(30)), b = node('kutu', { w: 50, h: 10 }), r = node('satir', { w: 200 }, a, b);
  layout(r, measure); assert.deepEqual([a.w, a.h, b.x], [150, 40, 150]);
});
test('sarma: yeni satıra geçer', () => {
  const ks = [60, 60, 60].map((w) => node('kutu', { w, h: 20 })), r = node('satir', { w: 140, wrap: true, gap: 10 }, ...ks);
  layout(r, measure); assert.deepEqual(ks.map((k) => [k.x, k.y]), [[0, 0], [70, 0], [0, 30]]); assert.equal(r.h, 50);
});
test('serbest konum: sağ alt, orta ve iki kenara gerilme', () => {
  const a = node('kutu', { w: 20, h: 20, right: 5, bottom: 5 }), b = node('kutu', { w: 20, h: 20, x: 'center', y: 'center' }), c = node('kutu', { x: 10, right: 10, h: 5, y: 0 }), r = node('kutu', { w: 100, h: 100 }, a, b, c);
  layout(r, measure); assert.deepEqual([a, b, c].map(box), [[75, 75, 20, 20], [40, 40, 20, 20], [10, 0, 80, 5]]);
});
test('fill payı grow ile bölünür, minW korunur', () => {
  const a = node('kutu', { w: 'fill', grow: 2, h: 1 }), b = node('kutu', { w: 'fill', h: 1 }), r = node('satir', { w: 300 }, a, b);
  layout(r, measure); assert.deepEqual([a.w, b.w], [200, 100]);
});
