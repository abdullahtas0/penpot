// Çizim yardımcıları: tasarim.mjs bunlarla ekranları tarif eder, bu dosya yerleştirip Penpot dosyasına çevirir.
import { existsSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { imageSize } from 'image-size';
import * as motor from './motor.mjs';
import { layout, isStack, isBoard, isAbs, sizing, crossAlign } from './yerlesim.mjs';
import { normalize, parseSvg } from './svg.mjs';
import { motionData } from './hareket.mjs';

const BOX = ['ad', 'w', 'h', 'minW', 'maxW', 'minH', 'maxH', 'grow', 'self', 'x', 'y', 'right', 'bottom', 'opacity', 'rotate', 'fill', 'stroke', 'radius', 'shadow', 'blur', 'bgBlur', 'blend', 'hareket', 'ratio'];
const STACK = ['gap', 'rowGap', 'pad', 'align', 'justify', 'wrap', 'clip'];
const TEXT = ['font', 'size', 'weight', 'italic', 'line', 'spacing', 'align', 'color', 'underline', 'strike', 'upper', 'stil'];
const PROPS = { ekran: [...BOX, ...STACK, 'yon'], satir: [...BOX, ...STACK], sutun: [...BOX, ...STACK], kutu: [...BOX, 'clip'], daire: BOX, yazi: [...BOX, ...TEXT], resim: [...BOX, 'fit'], svg: [...BOX, 'color'] };
const bad = (msg) => { throw new Error(msg); };
const isNode = (v) => v && typeof v === 'object' && v.pen === true;
const isPlain = (v) => v && typeof v === 'object' && !Array.isArray(v) && !isNode(v);

export function createDesign({ dir = process.cwd() } = {}) {
  const d = { dir, screens: [], tokens: null, tokenValues: new Map(), styles: {}, base: { font: 'Inter', size: 16, weight: 400, line: 1.35, spacing: 0, color: '#111111' }, name: 'Tasarım' };

  const make = (kind, p, rest = {}) => {
    for (const k of Object.keys(p)) if (!PROPS[kind].includes(k)) bad(`${kind}(${p.ad ? `"${p.ad}"` : ''}): bilinmeyen özellik "${k}". Olanlar: ${PROPS[kind].join(', ')}`);
    return { pen: true, kind, p, name: p.ad, ...rest };
  };
  const container = (kind) => (...args) => {
    const p = isPlain(args[0]) ? args.shift() : {};
    const kids = args.flat(Infinity).filter((c) => c !== null && c !== undefined && c !== false && c !== true);
    for (const c of kids) if (!isNode(c)) bad(`${kind}("${p.ad ?? ''}"): çocuk bir çizim öğesi olmalı, gelen: ${JSON.stringify(c)?.slice(0, 60)}. Yazıyı yazi() ile ver.`);
    const n = make(kind, p, { children: kids });
    n.pad = isStack(n) || kind === 'ekran' ? pads(p.pad) : [0, 0, 0, 0];
    n.gap = value(p.gap) ?? 0; n.rowGap = value(p.rowGap) ?? n.gap;
    return n;
  };
  const token = (v) => (typeof v === 'string' && /^\$[\w.-]+$/.test(v) ? v.slice(1) : null);
  const value = (v) => { const t = token(v); if (!t) return v; if (!d.tokenValues.has(t)) bad(`değişken yok: $${t}. Önce degisken({...}) ile tanımla.`); return d.tokenValues.get(t); };
  const list = (v) => (v === undefined ? [] : Array.isArray(v) ? v : [v]);
  function pads(v) { const a = list(v).map(value); const [t = 0, r = t, b = t, l = r] = a; return [t, r, b, l]; }
  const padTokens = (v) => { const a = list(v).map(token); const [t = null, r = t, b = t, l = r] = a; return [t, r, b, l]; };

  // Bir düğüm iki yerde kullanılırsa konumu karışır
  const claim = (n, seen, at) => { if (seen.has(n)) bad(`${at}: aynı öğe iki yerde kullanılmış ("${n.name ?? n.kind}"). Bir fonksiyon yaz ve her yerde yeniden çağır.`); seen.add(n); n.children?.forEach((c) => claim(c, seen, at)); };

  const api = {
    ad: (name) => { d.name = name; },
    degisken: (tree) => { d.tokens = tree; collectTokens(tree, d.tokenValues); },
    stil: (styles) => { for (const [k, s] of Object.entries(styles)) { for (const p of Object.keys(s)) if (!TEXT.includes(p)) bad(`stil "${k}": bilinmeyen özellik "${p}". Olanlar: ${TEXT.join(', ')}`); d.styles[k] = s; } },
    varsayilan: (s) => Object.assign(d.base, s),
    ekran: (...args) => {
      const p = isPlain(args[0]) ? args.shift() : {};
      const n = container('ekran')({ w: 390, h: 844, fill: '#FFFFFF', ...p }, ...args);
      if (!p.ad) bad('ekran: "ad" gerekli');
      if (d.screens.some((s) => s.name === p.ad)) bad(`"${p.ad}" adında iki ekran var`);
      // ekran, içinde tek dizilim olan bir karedir
      n.kind = p.yon === 'satir' ? 'satir' : p.yon === 'serbest' ? 'kutu' : 'sutun'; n.screen = true; n.p.clip ??= true;
      claim(n, new Set(d.screens.flatMap(all)), `ekran "${p.ad}"`);
      d.screens.push(n); return n;
    },
    satir: container('satir'), sutun: container('sutun'),
    kutu: (...args) => { const n = container('kutu')(...args); if (!n.children.length) { n.children = undefined; } return n; },
    daire: (p = {}) => make('daire', p),
    yazi: (text, p = {}) => {
      if (typeof p === 'string') p = { stil: p };
      const runs = list(text).map((r) => (isPlain(r) ? r : { text: String(r) }));
      if (!runs.map((r) => r.text).join('').length) bad(`yazi("${p.ad ?? ''}"): yazı boş`);
      const st = style(p), { align } = st; // yazi'de align yazının hizasıdır
      const n = make('yazi', p, { st, runs: runs.map((r) => ({ text: r.text, st: { ...st, ...style(r, st) } })), textAlign: align });
      n.name ??= runs.map((r) => r.text).join('').replace(/\s+/g, ' ').slice(0, 28); n.autoName = !p.ad;
      return n;
    },
    resim: (file, p = {}) => {
      const f = path.resolve(dir, file); if (!existsSync(f)) bad(`resim yok: ${f}`);
      const size = imageSize(readFileSync(f)); const ratio = p.ratio ?? (typeof p.w === 'number' && typeof p.h === 'number' ? p.w / p.h : size.width / size.height);
      return make('resim', p, { file: f, img: size, ratio, natural: { w: size.width, h: size.height }, name: p.ad ?? path.basename(f) });
    },
    svg: (src, p = {}) => {
      const text = /^\s*</.test(src) ? src : (() => { const f = path.resolve(dir, src); if (!existsSync(f)) bad(`svg yok: ${f}`); return readFileSync(f, 'utf8'); })();
      const art = parseSvg(text);
      return make('svg', p, { art, ratio: typeof p.w === 'number' && typeof p.h === 'number' ? p.w / p.h : art.w / art.h, natural: art, name: p.ad ?? 'svg' });
    },
    bilesen: (ad, fn) => (...args) => { const n = fn(...args); if (!isNode(n) || !n.children) bad(`bileşen "${ad}": satir, sutun ya da içi dolu kutu döndürmeli`); n.comp = { ad, fn, args }; n.name ??= ad; return n; },
    degrade: (angle, ...stops) => ({ gradient: 'linear', angle, stops }),
    isik: (...stops) => ({ gradient: 'radial', at: isPlain(stops[0]) ? stops.shift() : {}, stops }),
  };

  function style(p, base = d.base) {
    const named = p.stil ? d.styles[p.stil] ?? bad(`yazı stili yok: "${p.stil}". Tanımlı: ${Object.keys(d.styles).join(', ') || 'hiç yok'}`) : {};
    const s = { ...base, ...named }; for (const k of TEXT) if (p[k] !== undefined && k !== 'stil') s[k] = p[k];
    s.tokens = { fill: token(s.color), 'font-size': token(s.size) };
    s.color = value(s.color); s.size = value(s.size);
    const id = `gfont-${s.font.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, '-')}`, has = motor.fontInfo(id);
    if (!has) bad(`font bulunamadı: "${s.font}". Google Fonts adını aynen yaz.`);
    const want = `${s.weight}${s.italic ? 'italic' : ''}`;
    if (!has.includes(want)) bad(`"${s.font}" fontunda ${want} yok. Olanlar: ${has.join(', ')}`);
    s.id = id; return s;
  }

  return Object.assign(d, { api, value, token, list, padTokens });
}

const all = (n) => [n, ...(n.children || []).flatMap(all)];

function collectTokens(tree, out, at = []) {
  for (const [k, v] of Object.entries(tree)) {
    if (k.startsWith('$')) continue;
    if (v && typeof v === 'object' && '$value' in v) out.set([...at, k].join('.'), v.$type === 'color' || Number.isNaN(parseFloat(v.$value)) ? v.$value : parseFloat(v.$value));
    else if (v && typeof v === 'object') collectTokens(v, out, [...at, k]);
    else out.set([...at, k].join('.'), v);
  }
}
const dtcg = (tree) => Object.fromEntries(Object.entries(tree).map(([k, v]) => [k, k.startsWith('$') || (v && typeof v === 'object' && '$value' in v) ? v : v && typeof v === 'object' ? dtcg(v) : { $type: typeof v === 'string' && /^(#|rgb)/.test(v) ? 'color' : 'dimension', $value: String(v) }]));

export function color(v, at = '') {
  if (typeof v !== 'string') bad(`${at}renk okunamadı: ${JSON.stringify(v)}`);
  let m = /^#([0-9a-f]{3,8})$/i.exec(v);
  if (m && [3, 4, 6, 8].includes(m[1].length)) { let h = m[1]; if (h.length < 5) h = [...h].map((c) => c + c).join(''); return { color: `#${h.slice(0, 6).toLowerCase()}`, opacity: h.length === 8 ? +(parseInt(h.slice(6), 16) / 255).toFixed(3) : 1 }; }
  m = /^rgba?\(\s*(\d+)[\s,]+(\d+)[\s,]+(\d+)(?:\s*[,/]\s*([\d.]+)(%?))?\s*\)$/i.exec(v);
  if (m) return { color: `#${m.slice(1, 4).map((x) => Number(x).toString(16).padStart(2, '0')).join('')}`, opacity: m[4] === undefined ? 1 : parseFloat(m[4]) / (m[5] ? 100 : 1) };
  const NAMED = { white: '#ffffff', black: '#000000' }; if (NAMED[v]) return { color: NAMED[v], opacity: 1 };
  return bad(`${at}renk okunamadı: "${v}" (#rrggbb, #rrggbbaa ya da rgba() yaz)`);
}

// --- YAZI ÖLÇÜSÜ: bilinmeyenler toplanır, motor hepsini bir kerede ölçer
function measurer() {
  const known = new Map(); let missing = new Map();
  const key = (n, w) => JSON.stringify([n.runs.map((r) => [r.text, r.st.id, r.st.size, r.st.weight, r.st.italic, r.st.line, r.st.spacing, r.st.upper]), w === null ? null : Math.round(w * 100) / 100]);
  return {
    ask(n, w) {
      const k = key(n, w); if (known.has(k)) return known.get(k);
      missing.set(k, { n, w });
      const s = n.st.size, len = n.runs.reduce((t, r) => t + r.text.length, 0), full = len * s * 0.5;
      return w === null ? { width: full, height: s * n.st.line } : { width: w, height: Math.ceil(full / Math.max(w, 1)) * s * n.st.line };
    },
    async fill() {
      if (!missing.size) return false;
      const c = motor.createBuildContext(); c.addFile({ name: 'ölçü' }); c.addPage({ name: 'ölçü' }); c.addBoard({ name: 'ölçü', x: 0, y: 0, width: 10, height: 10 });
      const ids = [...missing].map(([k, { n, w }]) => [k, w, c.addText({ name: 'ö', x: 0, y: 0, width: w ?? 10, height: 10, growType: w === null ? 'auto-width' : 'auto-height', content: content(n) })]);
      const m = await motor.measureText(c);
      for (const [k, w, id] of ids) known.set(k, { width: w ?? Math.ceil(m[id].width), height: Math.ceil(m[id].height * 100) / 100 });
      missing = new Map(); return true;
    },
  };
}

function content(n) {
  const leaf = (st) => { const c = color(st.color); return { fontId: st.id, fontFamily: st.font, fontVariantId: st.italic ? (String(st.weight) === '400' ? 'italic' : `${st.weight}italic`) : String(st.weight) === '400' ? 'regular' : String(st.weight), fontWeight: String(st.weight), fontStyle: st.italic ? 'italic' : 'normal', fontSize: String(st.size), lineHeight: String(st.line), letterSpacing: String(st.spacing), textDecoration: st.underline ? 'underline' : st.strike ? 'line-through' : 'none', textTransform: st.upper ? 'uppercase' : 'none', fills: [{ fillColor: c.color, fillOpacity: c.opacity }] }; };
  const paragraphs = [[]];
  for (const r of n.runs) r.text.split('\n').forEach((t, i) => { if (i) paragraphs.push([]); paragraphs.at(-1).push({ ...leaf(r.st), text: t }); });
  const clean = (ps) => { const full = ps.filter((x) => x.text); return full.length ? full : [ps[0]]; };
  return { type: 'root', verticalAlign: 'top', children: [{ type: 'paragraph-set', children: paragraphs.map((ps) => ({ type: 'paragraph', ...leaf(ps[0] ? n.st : n.st), textAlign: n.textAlign ?? 'left', children: clean(ps) })) }] };
}

// --- YERLEŞTİR
export async function place(d) {
  if (!d.screens.length) bad('tasarım boş: en az bir ekran({ad: …}, …) gerekli');
  const m = measurer();
  const run = async (roots) => { for (let i = 0; i < 12; i++) { for (const r of roots) layout(r, m.ask); if (!(await m.fill())) return; } bad('yazı ölçüsü oturmadı'); };
  for (const s of d.screens) for (const n of all(s)) resolve(d, n);
  await run(d.screens);
  let x = 0; for (const s of d.screens) { s.x = x; s.y = 0; x += s.w + 80; }

  // Her bileşenin aslı ayrı sayfada, ilk kullanıldığı ölçüde durur; yapısı farklı olan ayrı asıl olur
  d.mains = new Map();
  const sign = (n) => `${n.kind}(${(n.children || []).map((c) => (c.comp ? `<${c.comp.ad}>` : '') + sign(c)).join()}${n.art ? n.art.paths.length : ''})`;
  let queue = d.screens.flatMap(all).filter((n) => n.comp);
  while (queue.length) {
    const fresh = [];
    for (const n of queue) {
      const k = `${n.comp.ad}|${sign(n)}`;
      if (!d.mains.has(k)) {
        const node = n.comp.fn(...n.comp.args); node.name ??= n.comp.ad; for (const c of all(node)) resolve(d, c);
        node.p = { ...node.p, w: n.w, h: n.h }; for (const p of ['x', 'y', 'right', 'bottom', 'self']) delete node.p[p];
        const same = [...d.mains.values()].filter((v) => v.ad === n.comp.ad).length;
        d.mains.set(k, { ad: n.comp.ad, title: same ? `${n.comp.ad} ${same + 1}` : n.comp.ad, node }); fresh.push(node);
      }
      n.main = d.mains.get(k);
    }
    await run(fresh); queue = fresh.flatMap((f) => (f.children || []).flatMap(all)).filter((n) => n.comp);
  }
  let y = 0; for (const { node } of d.mains.values()) { node.x = 0; node.y = y; y += node.h + 40; }
  d.warnings = d.screens.flatMap((s) => lint(s));
  return d;
}
function resolve(d, n) { for (const k of ['w', 'h', 'minW', 'maxW', 'minH', 'maxH']) if (n.p[k] !== undefined) { n.p = { ...n.p, [k]: d.value(n.p[k]) }; } }

// Taşan ve üst üste binen öğeler
function lint(screen) {
  const out = [], EPS = 1;
  const text = (n) => n.kind === 'yazi';
  (function walk(n, at) {
    const kids = n.children || [];
    if (text(n) && typeof n.p.h === 'number' && n.needH > n.h + EPS) out.push(`${at}: yazı ${Math.round(n.needH)} px, verilen yükseklik ${n.h} px`);
    for (const c of kids) {
      const where = `${at} > ${c.name ?? c.kind}`;
      const over = [['sağdan', c.x + c.w - n.w], ['alttan', c.y + c.h - n.h], ['soldan', -c.x], ['üstten', -c.y]].filter(([, v]) => v > EPS);
      const free = isAbs(c, n);
      if (over.length && (text(c) || !free)) out.push(`${where}: ${over.map(([s, v]) => `${s} ${Math.round(v)} px`).join(', ')} taşıyor`);
      walk(c, where);
    }
    const flat = kids.filter((c) => text(c) || !isAbs(c, n));
    for (let i = 0; i < flat.length; i++) for (let j = i + 1; j < flat.length; j++) { const a = flat[i], b = flat[j]; if (text(a) && text(b) && a.x + a.w > b.x + EPS && b.x + b.w > a.x + EPS && a.y + a.h > b.y + EPS && b.y + b.h > a.y + EPS) out.push(`${at}: "${a.name}" ile "${b.name}" üst üste biniyor`); }
  })(screen, screen.name);
  return out;
}

// --- PENPOT DOSYASI
const GROUPS = { fills: 'fill-group', strokes: 'stroke-group', shadow: 'shadow-group', blur: 'blur-group', backgroundBlur: 'blur-group', opacity: 'layer-effects-group', blendMode: 'layer-effects-group', name: 'name-group', r1: 'radius-group', r2: 'radius-group', r3: 'radius-group', r4: 'radius-group', layoutGap: 'layout-gap', layoutPadding: 'layout-padding', layoutAlignItems: 'layout-align-items', layoutJustifyContent: 'layout-justify-content', layoutItemHSizing: 'layout-item-h-sizing', layoutItemVSizing: 'layout-item-v-sizing', content: 'content-group' };

export function build(d) {
  // Kimlikler baştan verilir: kopya aslını, hareket hedefini sırasını beklemeden gösterir
  const real = motor.createBuildContext({ referer: 'pen', uniqueNames: false });
  const dry = new Proxy(real, { get: (t, k) => (/^(add(Board|Text|Rect|Circle|Path|Component)|closeBoard)$/.test(k) ? () => null : t[k]) });
  let c = real;
  for (const n of [...d.screens, ...[...d.mains.values()].map((m) => m.node)].flatMap(all)) { n.id = c.genId(); if (n.art) n.pathIds = n.art.paths.map(() => c.genId()); }
  const file = c.addFile({ name: d.name }), images = new Map();
  if (d.tokens) c.addTokensLib({ Tasarım: dtcg(d.tokens), $themes: [], $metadata: { tokenSetOrder: ['Tasarım'], activeSets: ['Tasarım'] } });

  const fillOf = (f, n) => {
    f = d.value(f);
    if (f?.gradient) {
      const stops = f.stops.map((s, i) => { const [v, at] = Array.isArray(s) ? s : [s]; const k = color(d.value(v)); return { ...k, offset: at ?? i / Math.max(1, f.stops.length - 1) }; });
      const a = ((f.angle ?? 180) - 90) * Math.PI / 180, dx = Math.cos(a), dy = Math.sin(a), len = Math.abs(n.w * dx) + Math.abs(n.h * dy);
      const pos = f.gradient === 'linear' ? { startX: 0.5 - dx * len / 2 / n.w, startY: 0.5 - dy * len / 2 / n.h, endX: 0.5 + dx * len / 2 / n.w, endY: 0.5 + dy * len / 2 / n.h } : { startX: f.at.x ?? 0.5, startY: f.at.y ?? 0.5, endX: f.at.x ?? 0.5, endY: (f.at.y ?? 0.5) + (f.at.r ?? 0.5) };
      return { fillOpacity: 1, fillColorGradient: { type: f.gradient, ...pos, width: 1, stops } };
    }
    const k = color(f); return { fillColor: k.color, fillOpacity: k.opacity };
  };
  const paint = (n) => {
    const { p } = n, o = {}, t = {};
    if (p.fill !== undefined) { const f = d.list(p.fill); o.fills = f.filter(Boolean).map((x) => fillOf(x, n)); if (f.length === 1 && d.token(f[0])) t.fill = d.token(f[0]); } else if (n.kind !== 'yazi' && n.kind !== 'resim') o.fills = [];
    if (p.stroke) { o.strokes = d.list(p.stroke).map((s) => { const st = typeof s === 'string' ? { color: s } : s, k = color(d.value(st.color)); if (d.token(st.color)) t.strokeColor = d.token(st.color); return { strokeColor: k.color, strokeOpacity: k.opacity, strokeWidth: st.width ?? 1, strokeStyle: st.style ?? 'solid', strokeAlignment: st.align ?? 'inner' }; }); }
    if (p.radius !== undefined) { const [a, b = a, e = a, f = b] = d.list(p.radius); [a, b, e, f].forEach((r, i) => { const max = Math.min(n.w, n.h) / 2; o[`r${i + 1}`] = Math.min(d.value(r), max); if (d.token(r)) t[`r${i + 1}`] = d.token(r); }); }
    if (p.shadow) o.shadow = d.list(p.shadow).map((s) => ({ id: c.genId(), style: s.inner ? 'inner-shadow' : 'drop-shadow', offsetX: s.x ?? 0, offsetY: s.y ?? 0, blur: s.blur ?? 0, spread: s.spread ?? 0, hidden: false, color: color(d.value(s.color ?? '#00000026')) }));
    if (p.blur) o.blur = { id: c.genId(), type: 'layer-blur', value: p.blur, hidden: false };
    if (p.bgBlur) o.backgroundBlur = { id: c.genId(), type: 'background-blur', value: p.bgBlur, hidden: false };
    if (p.opacity !== undefined) o.opacity = p.opacity;
    if (p.blend) o.blendMode = p.blend;
    return { o, t };
  };
  const flex = (n) => {
    const { p } = n, [p1, p2, p3, p4] = n.pad, t = {};
    for (const [k, v] of [['rowGap', p.rowGap ?? p.gap], ['columnGap', p.gap]]) if (d.token(v)) t[k] = d.token(v);
    d.padTokens(p.pad).forEach((v, i) => { if (v) t[`p${i + 1}`] = v; });
    const J = { between: 'space-between' }, column = n.kind === 'sutun';
    return { t, o: { layout: 'flex', layoutFlexDir: column ? 'column' : 'row', layoutGapType: 'multiple', layoutGap: { rowGap: column ? n.gap : n.rowGap, columnGap: n.gap }, layoutPaddingType: 'multiple', layoutPadding: { p1, p2, p3, p4 }, layoutAlignItems: crossAlign(n), layoutJustifyContent: J[p.justify] ?? p.justify ?? 'start', layoutAlignContent: 'start', layoutWrapType: p.wrap ? 'wrap' : 'nowrap' } };
  };
  const S = { fix: 'fix', fill: 'fill', hug: 'auto' };
  const item = (n, parent) => {
    const o = {}, hug = (axis) => { const s = parent ? sizing(n, parent, axis) : typeof n.p[axis] === 'number' ? 'fix' : 'hug'; return s === 'hug' && !(isStack(n) && !(axis === 'h' && n.p.ratio)) ? 'fix' : S[s]; };
    if (isStack(n) || (parent && isStack(parent))) { o.layoutItemHSizing = parent && isAbs(n, parent) && hug('w') === 'fill' ? 'fix' : hug('w'); o.layoutItemVSizing = parent && isAbs(n, parent) && hug('h') === 'fill' ? 'fix' : hug('h'); }
    if (parent && isStack(parent)) { if (isAbs(n, parent)) o.layoutItemAbsolute = true; if (n.p.self) o.layoutItemAlignSelf = n.p.self; for (const [k, v] of [['minW', 'MinW'], ['maxW', 'MaxW'], ['minH', 'MinH'], ['maxH', 'MaxH']]) if (n.p[k] !== undefined) o[`layoutItem${v}`] = n.p[k]; }
    return o;
  };
  const compact = (t) => Object.fromEntries(Object.entries(t).filter(([, v]) => v));

  // ox, oy: üst karenin sayfadaki yeri · rot: üstlerden gelen dönüş · ref: bileşenin aslındaki eş düğüm
  const emit = (n, ox, oy, parent, ref, where, rot = null, inComp = false) => {
    const at = where ? `${where} > ${n.name ?? n.kind}` : n.name ?? n.kind;
    try {
      let x = ox + n.x, y = oy + n.y;
      const { o, t } = paint(n), base = { id: n.id, name: n.name ?? { satir: 'Satır', sutun: 'Sütun', kutu: 'Kutu', daire: 'Daire' }[n.kind], width: Math.max(n.w, 0.01), height: Math.max(n.h, 0.01), ...o, ...item(n, parent) };
      const own = n.p.rotate ? { deg: n.p.rotate, cx: x + n.w / 2, cy: y + n.h / 2 } : null;
      const spins = [...(own ? [own] : []), ...(rot || [])];
      if (spins.length) { // her şekil kendi merkezinde döner, merkezi üstlerin dönüşüyle taşınır
        let cx = x + n.w / 2, cy = y + n.h / 2, deg = 0;
        for (const r of spins) { const a = r.deg * Math.PI / 180, dx = cx - r.cx, dy = cy - r.cy; cx = r.cx + dx * Math.cos(a) - dy * Math.sin(a); cy = r.cy + dx * Math.sin(a) + dy * Math.cos(a); deg += r.deg; }
        const a = deg * Math.PI / 180, m = [Math.cos(a), Math.sin(a), -Math.sin(a), Math.cos(a)];
        base.x = cx - n.w / 2; base.y = cy - n.h / 2; base.rotation = ((deg % 360) + 360) % 360;
        base.transform = { a: m[0], b: m[1], c: m[2], d: m[3], e: 0, f: 0 }; base.transformInverse = { a: m[0], b: -m[1], c: -m[2], d: m[3], e: 0, f: 0 };
      } else { base.x = x; base.y = y; }
      let tokens = t;
      if (parent && (n.children || n.kind === 'svg')) base.hideInViewer = true; // yalnız ekranlar sayfa sayılır
      if (isStack(n)) { const f = flex(n); Object.assign(base, f.o); tokens = { ...t, ...f.t }; }
      // içerik kadar yazının kutusu yukarı yuvarlanır; ortalanan yerde yazı da kutusunda ortalanır
      if (n.kind === 'yazi' && !n.textAlign && parent && !isAbs(n, parent) && (n.p.self ?? (parent.kind === 'sutun' ? crossAlign(parent) : parent.p.justify)) === 'center') n.textAlign = 'center';
      if (n.kind === 'yazi') { base.content = content(n); base.growType = n.oneLine && n.p.w === undefined && sizing(n, parent, 'w') === 'hug' ? 'auto-width' : 'auto-height'; if (typeof n.p.h === 'number') base.growType = 'fixed'; for (const [k, v] of Object.entries({ fill: n.st.tokens.fill, fontSize: n.st.tokens['font-size'] })) if (v) tokens[k] = v; }
      if (n.kind === 'resim') base.fills = [{ fillOpacity: 1, fillImage: { ...image(n.file, n.img), keepAspectRatio: n.p.fit !== 'stretch' } }];
      if (n.p.hareket) base.motions = d.list(n.p.hareket).map((h) => motionData(h, n, { id: () => c.genId(), look: (l, target) => { const q = paint({ kind: target.kind, w: target.w, h: target.h, p: l }).o; if (!l.fill) delete q.fills; return q; } }));
      if (Object.keys(compact(tokens)).length) base.appliedTokens = compact(tokens);

      // bileşen bilgisi
      let inner = ref;
      if (n.comp) { Object.assign(base, { componentId: n.main.cid, componentFile: file, ...(inComp ? {} : { componentRoot: true }) }); if (!ref) inner = n.main.node; }
      const twin = n.comp && !ref ? n.main.node : ref;
      n.attrs = { ...base, relX: n.x, relY: n.y };
      if (twin) { base.shapeRef = twin.id; const touched = touchedGroups(n, twin, n.comp && !ref); if (touched.length) base.touched = touched; }

      if (n.kind === 'svg') { c.addBoard({ ...base, showContent: true }); emitSvg(n, x, y, twin, spins); c.closeBoard(); }
      else if (n.children) {
        c.addBoard({ ...base, showContent: !n.p.clip });
        if (n.isMain) { c.addComponent({ componentId: n.isMain.cid, fileId: file, frameId: n.id, name: n.isMain.title }); }
        const pairs = n.children.map((k, i) => [k, inner?.children?.[i]]);
        // Penpot'ta esnek karenin son katmanı ilk öğedir ve en alta boyanır: sıra ters yazılır, sonraki öğe üstte kalır
        const order = isStack(n) ? pairs.reverse() : pairs;
        for (const [k, r] of order) emit(k, x, y, n, r, at, spins.length ? spins : null, inComp || !!n.comp || !!n.isMain);
        c.closeBoard();
      } else if (n.kind === 'yazi') c.addText(base);
      else if (n.kind === 'daire') c.addCircle(base);
      else c.addRect(base);
    } catch (e) {
      if (e.pen) throw e;
      const why = e.explain ?? e.data?.explain; throw Object.assign(new Error(`${at}: ${e.message}${why ? ` · ${String(typeof why === 'string' ? why : JSON.stringify(why)).slice(0, 400)}` : ''}`), { pen: true, cause: e });
    }
  };
  const touchedGroups = (n, twin, root) => {
    const a = n.attrs, b = twin.attrs, out = new Set(), strip = (v) => JSON.stringify(v, (k, x) => (k === 'id' ? undefined : x));
    for (const [k, g] of Object.entries(GROUPS)) if (!(root && k === 'name') && strip(a[k]) !== strip(b[k])) { if (k === 'content') { const text = (x) => x.runs.map((r) => r.text).join('\n'); out.add(g); if (text(n) !== text(twin)) out.add('text-content-text'); if (strip(n.st) !== strip(twin.st)) out.add('text-content-attribute'); } else out.add(g); }
    if (Math.abs(a.width - b.width) > 0.01 || Math.abs(a.height - b.height) > 0.01 || (!root && (Math.abs(a.relX - b.relX) > 0.01 || Math.abs(a.relY - b.relY) > 0.01))) out.add('geometry-group');
    return [...out];
  };
  const image = (f, size) => {
    if (!images.has(f)) { const type = { jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', webp: 'image/webp', gif: 'image/gif' }[size.type] ?? bad(`resim türü desteklenmiyor: ${size.type}`); images.set(f, c.getMediaAsImage(c.addFileMedia({ name: path.basename(f), width: size.width, height: size.height }, new Blob([readFileSync(f)], { type })))); }
    return images.get(f);
  };
  const emitSvg = (n, x, y, twin, spins) => {
    const { art } = n, k = Math.min(n.w / art.w, n.h / art.h), dx = x + (n.w - art.w * k) / 2 - art.x * k, dy = y + (n.h - art.h * k) / 2 - art.y * k, cur = n.p.color ?? null;
    const same = twin && JSON.stringify(twin.art.paths) === JSON.stringify(art.paths) && Math.abs(twin.w - n.w) < 0.01 && Math.abs(twin.h - n.h) < 0.01, ink0 = twin && twin.p.color === n.p.color;
    art.paths.forEach((p, i) => {
      const view = `translate(${dx} ${dy}) scale(${k})`, spin = spins.map((r) => `rotate(${r.deg} ${r.cx} ${r.cy})`);
      const { d: data, box } = normalize(p.d, [...p.transforms, view, ...spin]);
      const scale = k * p.transforms.reduce((s, t) => s * Math.sqrt(Math.abs(det(t))), 1);
      const tok = {};
      const ink = (v, op, kind) => {
        if (v?.stops) { const u = v.user ? (pt) => { const m = normalize(`M${pt[0]} ${pt[1]}`, [...p.transforms, view, ...spin]).box; return [(m.x - box.x) / (box.w || 1), (m.y - box.y) / (box.h || 1)]; } : (pt) => pt; const [a, b] = [u(v.a), u(v.b)]; return { gradient: { type: v.type, startX: a[0], startY: a[1], endX: b[0], endY: b[1], width: 1, stops: v.stops.map((s) => { const q = color(s.color); return { color: q.color, opacity: +(q.opacity * s.opacity * op * p.opacity).toFixed(3), offset: s.offset }; }) } }; }
        const raw = v === 'currentColor' ? cur ?? p.color ?? d.base.color : v; if (d.token(raw)) tok[kind] = d.token(raw);
        const q = color(d.value(raw), 'svg: '); return { color: q.color, opacity: +(q.opacity * op * p.opacity).toFixed(3) };
      };
      const f = p.fill && ink(p.fill, p.fillOpacity, 'fill'), s = p.stroke && ink(p.stroke, p.strokeOpacity, 'strokeColor'), id = n.pathIds[i];
      const closed = /Z$/.test(data), cap = !closed && { round: 'round', square: 'square' }[p.cap];
      c.addPath({ id, name: p.name, content: data, fills: f ? [f.gradient ? { fillOpacity: 1, fillColorGradient: f.gradient } : { fillColor: f.color, fillOpacity: f.opacity }] : [],
        strokes: s ? [{ ...(s.gradient ? { strokeColorGradient: s.gradient, strokeOpacity: 1 } : { strokeColor: s.color, strokeOpacity: s.opacity }), strokeWidth: p.strokeWidth * scale, strokeAlignment: 'center', strokeStyle: p.dash ? 'dashed' : 'solid', ...(p.dash ? { strokeDash: p.dash[0] * scale, strokeGap: (p.dash[1] ?? p.dash[0]) * scale } : {}), ...(cap ? { strokeCapStart: cap, strokeCapEnd: cap } : {}) }] : [], // boş verilmezse Penpot 1 px siyah çizgi koyar
        ...(p.rule === 'evenodd' ? { svgAttrs: { fillRule: 'evenodd' } } : {}), ...(Object.keys(tok).length ? { appliedTokens: tok } : {}),
        ...(twin?.pathIds?.[i] ? { shapeRef: twin.pathIds[i], touched: [...(same ? [] : ['geometry-group']), ...(same && ink0 ? [] : ['fill-group', 'stroke-group'])] } : {}) });
    });
  };

  for (const m of d.mains.values()) { m.cid = c.genId(); m.node.isMain = m; m.node.name = m.title; }
  const mains = () => d.mains.forEach((m) => emit(m.node, 0, 0, null, null, 'Bileşenler'));
  // Kopyalar aslından farkını bilsin diye asıllar önce boşa dolaşılır; sayfa sırası Ekranlar, Bileşenler
  c = dry; mains(); c = real;
  const page = c.addPage({ name: 'Ekranlar' });
  for (const s of [...d.screens].reverse()) emit(s, 0, 0, null, null, ''); // izleyicide ilk ekran en üstteki katmandır
  c.closePage();
  if (d.mains.size) { c.addPage({ name: 'Bileşenler' }); mains(); c.closePage(); }
  c.closeFile();
  d.fileId = file; d.pageId = page; d.context = c;
  return c;
}
const det = (t) => { const m = /(\w+)\(([^)]*)\)/g; let v = 1; for (const [, k, a] of t.matchAll(m)) { const x = a.trim().split(/[\s,]+/).map(Number); if (k === 'scale') v *= x[0] * (x[1] ?? x[0]); if (k === 'matrix') v *= x[0] * x[3] - x[1] * x[2]; } return v; };
