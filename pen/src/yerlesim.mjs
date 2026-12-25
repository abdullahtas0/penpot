// Yerleşim: düğüm ağacına x, y, w, h verir. Kurallar CSS flex gibi: ölçü sayı, 'fill' ya da 'hug'.
// Yazı ölçüsü `measure(node, width|null)` ile sorulur; henüz bilinmiyorsa tahmin döner ve çağıran yeniden dizer.
export const isStack = (n) => n.kind === 'satir' || n.kind === 'sutun';
export const isBoard = (n) => isStack(n) || n.kind === 'kutu' || n.kind === 'ekran';
const row = (n) => n.kind === 'satir';
export const isAbs = (c, parent) => !isStack(parent) || ['x', 'y', 'right', 'bottom'].some((k) => c.p[k] !== undefined);
const num = (v) => typeof v === 'number';
const clamp = (n, axis, v) => Math.max(n.p[axis === 'w' ? 'minW' : 'minH'] ?? 0, Math.min(n.p[axis === 'w' ? 'maxW' : 'maxH'] ?? Infinity, v));
const sum = (a) => a.reduce((x, y) => x + y, 0);
const flow = (n) => n.children.filter((c) => !isAbs(c, n));
const half = (v) => Math.round(v * 2) / 2;

export const crossAlign = (n) => n.p.align ?? (row(n) ? 'center' : 'stretch');
// Esnek ölçü: 'fill' yazılmış ya da sütunda ölçüsü verilmemiş (stretch) çocuk
export function sizing(c, parent, axis) {
  const v = c.p[axis];
  if (num(v)) return 'fix';
  if (v === 'fill') return 'fill';
  if (v === 'hug' || c.p.ratio && axis === 'h') return 'hug';
  if (isAbs(c, parent)) return c.p[axis === 'w' ? 'x' : 'y'] !== undefined && c.p[axis === 'w' ? 'right' : 'bottom'] !== undefined ? 'fill' : 'hug';
  const cross = row(parent) ? 'h' : 'w';
  if (axis === cross && (c.p.self ?? crossAlign(parent)) === 'stretch' && c.kind !== 'svg') return 'fill';
  return 'hug';
}

export function layout(root, measure) {
  const natW = (n) => {
    if (num(n.p.w)) return n.p.w;
    let v = 0;
    if (n.kind === 'yazi') v = measure(n, null).width;
    else if (n.kind === 'svg' || n.kind === 'resim') v = num(n.p.h) ? n.p.h * n.ratio : n.natural.w;
    else if (isStack(n)) {
      const ks = flow(n).map(natW);
      v = n.pad[1] + n.pad[3] + (row(n) ? sum(ks) + n.gap * Math.max(0, ks.length - 1) : Math.max(0, ...ks));
    } else if (n.children) v = Math.max(0, ...n.children.map((c) => natW(c) + (num(c.p.x) ? c.p.x : 0) + (num(c.p.right) ? c.p.right : 0)));
    return clamp(n, 'w', v);
  };

  const lines = (n, inner) => {
    const ks = flow(n);
    if (!n.p.wrap) return [ks];
    const out = [[]]; let used = 0;
    for (const c of ks) {
      const w = Math.min(natW(c), inner);
      if (out.at(-1).length && used + n.gap + w > inner + 0.01) { out.push([]); used = 0; }
      used += (out.at(-1).length ? n.gap : 0) + w; out.at(-1).push(c);
    }
    return out;
  };

  const setW = (n, w) => {
    n.w = w;
    if (!n.children) return;
    const inner = w - n.pad[1] - n.pad[3];
    if (isStack(n)) {
      if (row(n)) {
        n.lines = lines(n, inner);
        for (const line of n.lines) {
          const free = inner - n.gap * Math.max(0, line.length - 1);
          const fills = line.filter((c) => c.p.w === 'fill'), rest = line.filter((c) => c.p.w !== 'fill');
          const ws = new Map(rest.map((c) => [c, natW(c)]));
          // Sığmazsa ölçüsü verilmemiş yazı ve dizilimler daralır
          let over = sum([...ws.values()]) + sum(fills.map((c) => c.p.minW ?? 0)) - free;
          const soft = rest.filter((c) => c.p.w === undefined && (c.kind === 'yazi' || isStack(c)));
          if (over > 0.01 && soft.length) { const total = sum(soft.map((c) => ws.get(c))); for (const c of soft) ws.set(c, Math.max(1, ws.get(c) - over * ws.get(c) / total)); over = 0; }
          const left = Math.max(0, free - sum([...ws.values()])), grow = sum(fills.map((c) => c.p.grow ?? 1));
          for (const c of line) setW(c, clamp(c, 'w', c.p.w === 'fill' ? left * (c.p.grow ?? 1) / grow : ws.get(c)));
        }
      } else for (const c of flow(n)) setW(c, clamp(c, 'w', sizing(c, n, 'w') === 'fill' ? inner : num(c.p.w) ? c.p.w : Math.min(natW(c), inner)));
    }
    for (const c of n.children.filter((k) => isAbs(k, n))) {
      const s = sizing(c, n, 'w'), room = w - (num(c.p.x) ? c.p.x : 0) - (num(c.p.right) ? c.p.right : 0);
      setW(c, clamp(c, 'w', s === 'fill' ? room : num(c.p.w) ? c.p.w : Math.min(natW(c), Math.max(room, 1))));
    }
  };

  const natH = (n) => {
    if (num(n.p.h)) return n.p.h;
    if (n.p.ratio) return n.w / n.p.ratio;
    let v = 0;
    if (n.kind === 'yazi') v = textHeight(n);
    else if (n.kind === 'svg' || n.kind === 'resim') v = n.w / n.ratio;
    else if (isStack(n)) {
      if (row(n)) v = sum(n.lines.map((l) => Math.max(0, ...l.map(natH)))) + n.rowGap * (n.lines.length - 1);
      else { const ks = flow(n).map(natH); v = sum(ks) + n.gap * Math.max(0, ks.length - 1); }
      v += n.pad[0] + n.pad[2];
    } else if (n.children) v = Math.max(0, ...n.children.map((c) => natH(c) + (num(c.p.y) ? c.p.y : 0) + (num(c.p.bottom) ? c.p.bottom : 0)));
    return clamp(n, 'h', v);
  };
  const textHeight = (n) => {
    const free = measure(n, null);
    n.oneLine = n.w >= free.width - 0.01;
    return n.oneLine ? free.height : measure(n, n.w).height;
  };

  const setH = (n, h) => {
    n.h = h;
    if (n.kind === 'yazi') n.needH = textHeight(n);
    if (!n.children) return;
    const inner = h - n.pad[0] - n.pad[2];
    if (isStack(n)) {
      if (row(n)) {
        let y = n.pad[0];
        const lineHs = n.lines.map((l) => (n.lines.length === 1 ? inner : Math.max(0, ...l.map(natH))));
        n.lines.forEach((line, i) => {
          for (const c of line) setH(c, clamp(c, 'h', sizing(c, n, 'h') === 'fill' ? lineHs[i] : natH(c)));
          main(n, line, 'x', 'w', n.pad[3], n.w - n.pad[1] - n.pad[3]);
          for (const c of line) c.y = cross(n, c, y, lineHs[i], c.h);
          y += lineHs[i] + n.rowGap;
        });
      } else {
        const ks = flow(n), fills = ks.filter((c) => c.p.h === 'fill'), hs = new Map(ks.filter((c) => c.p.h !== 'fill').map((c) => [c, natH(c)]));
        const left = Math.max(0, inner - n.gap * Math.max(0, ks.length - 1) - sum([...hs.values()])), grow = sum(fills.map((c) => c.p.grow ?? 1));
        for (const c of ks) setH(c, clamp(c, 'h', hs.get(c) ?? left * (c.p.grow ?? 1) / grow));
        main(n, ks, 'y', 'h', n.pad[0], inner);
        for (const c of ks) c.x = cross(n, c, n.pad[3], n.w - n.pad[1] - n.pad[3], c.w);
      }
    }
    for (const c of n.children.filter((k) => isAbs(k, n))) {
      const { x, y, right, bottom } = c.p;
      setH(c, clamp(c, 'h', sizing(c, n, 'h') === 'fill' ? h - (y ?? 0) - (bottom ?? 0) : natH(c)));
      c.x = x === 'center' ? half((n.w - c.w) / 2) : num(x) ? x : num(right) ? n.w - right - c.w : 0;
      c.y = y === 'center' ? half((h - c.h) / 2) : num(y) ? y : num(bottom) ? h - bottom - c.h : 0;
    }
  };
  const main = (n, ks, pos, size, start, inner) => {
    const free = inner - sum(ks.map((c) => c[size])) - n.gap * Math.max(0, ks.length - 1), j = n.p.justify ?? 'start';
    let at = start + (j === 'center' ? free / 2 : j === 'end' ? free : 0);
    const extra = j === 'between' && ks.length > 1 ? Math.max(0, free) / (ks.length - 1) : 0;
    for (const c of ks) { c[pos] = half(at); at += c[size] + n.gap + extra; }
  };
  const cross = (n, c, start, inner, size) => { const a = c.p.self ?? crossAlign(n); return half(start + (a === 'center' ? (inner - size) / 2 : a === 'end' ? inner - size : 0)); };

  setW(root, clamp(root, 'w', num(root.p.w) ? root.p.w : natW(root)));
  setH(root, natH(root));
  root.x ??= 0; root.y ??= 0;
}
