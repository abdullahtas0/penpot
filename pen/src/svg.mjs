// SVG'yi Penpot'un düzenlenebilir yollarına çevirir. Desteklenmeyen öğede sessiz kalmaz, hata verir.
import svgpath from 'svgpath';

const ATTR = /([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
export function parseXml(src) {
  const root = { tag: '#', attrs: {}, children: [] }, stack = [root];
  const re = /<!--[\s\S]*?-->|<\?[\s\S]*?\?>|<!DOCTYPE[^>]*>|<(\/?)([\w:-]+)((?:\s+[\w:-]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(\/?)>|([^<]+)/gi;
  for (const m of src.matchAll(re)) {
    if (m[5]?.trim()) stack.at(-1).text = (stack.at(-1).text || '') + m[5];
    if (!m[2]) continue;
    if (m[1]) { if (stack.length > 1 && stack.at(-1).tag === m[2]) stack.pop(); else throw new Error(`svg bozuk: </${m[2]}> beklenmiyordu`); continue; }
    const el = { tag: m[2], attrs: Object.fromEntries([...m[3].matchAll(ATTR)].map((a) => [a[1], a[2] ?? a[3]])), children: [] };
    stack.at(-1).children.push(el);
    if (!m[4]) stack.push(el);
  }
  if (stack.length > 1) throw new Error(`svg bozuk: <${stack.at(-1).tag}> kapanmamış`);
  return root;
}

const INHERIT = ['fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-dasharray', 'fill-opacity', 'stroke-opacity', 'fill-rule', 'color'];
const n = (v, d = 0) => (v === undefined ? d : parseFloat(v));
const poly = (pts) => { const v = (pts || '').trim().split(/[\s,]+/).map(Number); let d = ''; for (let i = 0; i + 1 < v.length; i += 2) d += `${i ? 'L' : 'M'}${v[i]} ${v[i + 1]}`; return d; };
const ellipse = (cx, cy, rx, ry) => `M${cx - rx} ${cy}A${rx} ${ry} 0 1 1 ${cx + rx} ${cy}A${rx} ${ry} 0 1 1 ${cx - rx} ${cy}Z`;
const SHAPES = {
  path: (a) => a.d || '',
  rect: (a) => { const x = n(a.x), y = n(a.y), w = n(a.width), h = n(a.height), rx = Math.min(n(a.rx ?? a.ry), w / 2), ry = Math.min(n(a.ry ?? a.rx), h / 2); return rx && ry ? `M${x + rx} ${y}H${x + w - rx}A${rx} ${ry} 0 0 1 ${x + w} ${y + ry}V${y + h - ry}A${rx} ${ry} 0 0 1 ${x + w - rx} ${y + h}H${x + rx}A${rx} ${ry} 0 0 1 ${x} ${y + h - ry}V${y + ry}A${rx} ${ry} 0 0 1 ${x + rx} ${y}Z` : `M${x} ${y}H${x + w}V${y + h}H${x}Z`; },
  circle: (a) => ellipse(n(a.cx), n(a.cy), n(a.r), n(a.r)),
  ellipse: (a) => ellipse(n(a.cx), n(a.cy), n(a.rx), n(a.ry)),
  line: (a) => `M${n(a.x1)} ${n(a.y1)}L${n(a.x2)} ${n(a.y2)}`,
  polyline: (a) => poly(a.points),
  polygon: (a) => `${poly(a.points)}Z`,
};
const SKIP = new Set(['title', 'desc', 'defs', 'metadata', 'linearGradient', 'radialGradient']);

// yalnız mutlak M L C Z kalır
export function normalize(d, transforms = []) {
  let p = svgpath(d); if (p.err) throw new Error(`svg yolu okunamadı: ${p.err}`);
  for (const t of transforms) p = p.transform(t);
  let out = '', qx = 0, qy = 0;
  const f = (v) => +v.toFixed(3), c = (...v) => { out += `C${v.map(f).join(' ')}`; };
  const box = [Infinity, Infinity, -Infinity, -Infinity], see = (x, y) => { box[0] = Math.min(box[0], x); box[1] = Math.min(box[1], y); box[2] = Math.max(box[2], x); box[3] = Math.max(box[3], y); };
  p.abs().unarc().unshort().iterate((s, _i, x, y) => {
    const [k, ...v] = s;
    if (k === 'M' || k === 'L') out += `${k}${f(v[0])} ${f(v[1])}`;
    else if (k === 'H') out += `L${f(v[0])} ${f(y)}`;
    else if (k === 'V') out += `L${f(x)} ${f(v[0])}`;
    else if (k === 'C') c(...v);
    else if (k === 'Q') { [qx, qy] = v; c(x + 2 * (qx - x) / 3, y + 2 * (qy - y) / 3, v[2] + 2 * (qx - v[2]) / 3, v[3] + 2 * (qy - v[3]) / 3, v[2], v[3]); }
    else if (/z/i.test(k)) out += 'Z';
    else throw new Error(`svg yolunda desteklenmeyen komut: ${k}`);
    if (k === 'H') see(v[0], y); else if (k === 'V') see(x, v[0]);
    else if (k === 'C' || k === 'Q') { // gerçek sınır: denetim noktaları değil, eğrinin kendisi
      const P = k === 'C' ? [x, y, ...v] : [x, y, x + 2 * (qx - x) / 3, y + 2 * (qy - y) / 3, v[2] + 2 * (qx - v[2]) / 3, v[3] + 2 * (qy - v[3]) / 3, v[2], v[3]];
      for (let i = 0; i <= 16; i++) { const t = i / 16, u = 1 - t, b = [u * u * u, 3 * u * u * t, 3 * u * t * t, t * t * t]; see(b[0] * P[0] + b[1] * P[2] + b[2] * P[4] + b[3] * P[6], b[0] * P[1] + b[1] * P[3] + b[2] * P[5] + b[3] * P[7]); }
    } else if (v.length) see(v[0], v[1]);
  });
  return { d: out, box: { x: box[0], y: box[1], w: box[2] - box[0], h: box[3] - box[1] } };
}

const pct = (v, d) => (v === undefined ? d : String(v).endsWith('%') ? parseFloat(v) / 100 : parseFloat(v));
function gradientOf(el, defs) {
  const a = el.attrs, linear = el.tag === 'linearGradient', from = defs.get((a.href || a['xlink:href'] || '').slice(1));
  if (a.gradientTransform) throw new Error(`svg: gradientTransform desteklenmiyor (#${a.id}); degradeyi dönüşümsüz yaz`);
  const stops = (el.children.length ? el : from)?.children.filter((s) => s.tag === 'stop').map((s) => { const st = style(s.attrs); return { color: st['stop-color'] || '#000000', opacity: n(st['stop-opacity'], 1), offset: pct(st.offset, 0) }; }) || [];
  return { type: linear ? 'linear' : 'radial', user: a.gradientUnits === 'userSpaceOnUse', stops,
    ...(linear ? { a: [pct(a.x1, 0), pct(a.y1, 0)], b: [pct(a.x2, 1), pct(a.y2, 0)] } : { a: [pct(a.cx, 0.5), pct(a.cy, 0.5)], b: [pct(a.cx, 0.5), pct(a.cy, 0.5) + pct(a.r, 0.5)] }) };
}
const style = (attrs) => ({ ...attrs, ...Object.fromEntries((attrs.style || '').split(';').map((s) => s.split(':').map((x) => x.trim())).filter((x) => x.length === 2)) });

// → { w, h, paths: [{ d(box'a göre ölçeksiz), transforms, fill, stroke … }] }
export function parseSvg(src) {
  const svg = parseXml(src).children.find((c) => c.tag === 'svg');
  if (!svg) throw new Error('svg içinde <svg> yok');
  const vb = (svg.attrs.viewBox || `0 0 ${n(svg.attrs.width, 24)} ${n(svg.attrs.height, 24)}`).trim().split(/[\s,]+/).map(Number);
  const defs = new Map(), paths = [];
  (function find(el) { if (el.attrs.id) defs.set(el.attrs.id, el); el.children.forEach(find); })(svg);
  const paint = (v) => { if (!v || v === 'none' || v === 'transparent') return null; const m = /^url\(["']?#([^)"']+)["']?\)/.exec(v); if (!m) return v; const g = defs.get(m[1]); if (!g || !/Gradient$/.test(g.tag)) throw new Error(`svg: ${v} bulunamadı ya da desteklenmiyor`); return gradientOf(g, defs); };
  (function walk(el, inh, tf, opacity) {
    if (SKIP.has(el.tag)) return;
    const st = style(el.attrs), cur = { ...inh };
    for (const k of INHERIT) if (st[k] !== undefined && st[k] !== 'inherit') cur[k] = st[k];
    for (const k of ['clip-path', 'mask', 'filter']) if (st[k] && st[k] !== 'none') throw new Error(`svg: ${k} desteklenmiyor (<${el.tag}>)`);
    if (st.display === 'none') return;
    const t = st.transform ? [st.transform, ...tf] : tf, o = opacity * n(st.opacity, 1);
    if (el.tag === 'svg' || el.tag === 'g') { el.children.forEach((c) => walk(c, cur, t, o)); return; }
    if (el.tag === 'use') { const ref = defs.get((st.href || st['xlink:href'] || '').slice(1)); if (!ref) throw new Error('svg: <use> hedefi yok'); walk(ref, cur, [`translate(${n(st.x)} ${n(st.y)})`, ...t], o); return; }
    if (!SHAPES[el.tag]) throw new Error(`svg: <${el.tag}> desteklenmiyor${el.tag === 'text' ? '; yazıyı yazi() ile ver' : ''}`);
    const d = SHAPES[el.tag](st); if (!d) return;
    const fill = paint(cur.fill ?? '#000000'), stroke = paint(cur.stroke);
    if (!fill && !stroke) return;
    paths.push({ name: st.id || el.tag, d, transforms: t, opacity: o, color: cur.color, fill: el.tag === 'line' ? null : fill, fillOpacity: n(cur['fill-opacity'], 1), rule: cur['fill-rule'], stroke, strokeOpacity: n(cur['stroke-opacity'], 1), strokeWidth: n(cur['stroke-width'], 1), cap: cur['stroke-linecap'], dash: cur['stroke-dasharray'] && cur['stroke-dasharray'] !== 'none' ? cur['stroke-dasharray'].trim().split(/[\s,]+/).map(Number) : null });
  })(svg, {}, [], 1);
  if (!paths.length) throw new Error('svg içinde çizilecek şekil yok');
  return { x: vb[0], y: vb[1], w: vb[2], h: vb[3], paths };
}
