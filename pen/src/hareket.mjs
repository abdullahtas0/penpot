// Hareketler: tasarim.mjs'deki kısa yazımı Penpot'un kendi hareket verisine çevirir, kare kare önizler.
import * as motor from './motor.mjs';
import { sheet } from './pafta.mjs';
const TRIGGERS = ['hover', 'press', 'appear', 'scroll', 'loop', 'drag'];
const KEYS = ['trigger', 'duration', 'delay', 'easing', 'origin', 'stagger', 'amount', 'repeat', 'range', 'direction', 'marquee', 'drag', 'haptic', 'targets', 'steps', 'from', 'to', 'look', 'split'];
const bad = (m) => { throw new Error(`hareket: ${m}`); };

export function motionData(h, owner, { id, look }) {
  for (const k of Object.keys(h)) if (!KEYS.includes(k)) bad(`bilinmeyen özellik "${k}". Olanlar: ${KEYS.join(', ')}`);
  if (!TRIGGERS.includes(h.trigger)) bad(`trigger şunlardan biri olmalı: ${TRIGGERS.join(', ')}`);
  const easing = h.easing === 'spring' ? { type: 'spring', bounce: 0.2 } : h.easing?.spring !== undefined ? { type: 'spring', bounce: h.easing.spring } : h.easing ?? (h.trigger === 'drag' ? { type: 'spring', bounce: 0.2 } : h.trigger === 'scroll' ? 'linear' : h.trigger === 'loop' ? 'ease-in-out' : 'ease-out');
  if (easing.bounce > 0.5) bad('yay sekmesi (spring) en çok 0.5 olabilir');
  if (h.trigger === 'scroll' && easing.type) bad('kaydırma hareketi yay (spring) kullanamaz; eğri ver');
  if (h.trigger === 'drag' && !easing.type) bad('sürükleme yay ister: easing: { spring: 0.2 }');
  const steps = (t) => {
    const s = t.steps ?? h.steps ?? [...(t.from ?? h.from ? [{ at: 0, ...(t.from ?? h.from) }] : []), ...(t.to ?? h.to ? [{ at: 1, ...(t.to ?? h.to) }] : [])];
    if (!s.length && !(t.look ?? h.look) && !h.marquee) bad('steps, from ya da to gerekli');
    return s.length ? s : [{ at: 1 }];
  };
  const targets = (h.targets ?? [owner]).map((t) => {
    const o = t?.pen ? { node: t } : t; if (!o?.node?.pen) bad('targets içine çizim öğesi (değişkeni) ya da { node, … } yaz');
    if (!o.node.id) bad(`hedef "${o.node.name ?? o.node.kind}" hiçbir ekranda yok`);
    const l = o.look ?? h.look; if (l && !['hover', 'press'].includes(h.trigger)) bad('look yalnız hover ve press ile olur');
    const sp = o.split ?? h.split; if (sp && h.trigger !== 'appear') bad('split yalnız appear ile olur');
    return { shape: o.node.id, steps: steps(o), ...(l ? { look: look(l, o.node) } : {}), ...(sp ? { split: { by: 'word', each: 60, ...sp } } : {}) };
  });
  const pick = Object.fromEntries(['stagger', 'amount', 'repeat', 'range', 'direction', 'haptic'].filter((k) => h[k] !== undefined).map((k) => [k, h[k]]));
  return { id: id(), trigger: h.trigger, duration: h.duration ?? { hover: 200, press: 120, appear: 600, scroll: 0, loop: 2000, drag: 350 }[h.trigger], delay: h.delay ?? 0, easing, origin: h.origin ?? 'center', ...pick,
    ...(h.marquee ? { marquee: { direction: 'left', speed: 60, gap: 40, hoverSpeed: 0, ...h.marquee } } : {}), ...(h.trigger === 'drag' ? { drag: { axis: 'x', distance: 160, ...(h.drag?.snaps ? {} : { release: 'back' }), ...h.drag } } : {}), targets };
}

// Bir hareketin eşit aralıklı kareleri, tek şerit PNG. Kelime kelime yazı ve kayan şerit yalnız Penpot'ta oynar.
export async function strip(design, motion, screen, { frames = 6, scale = 1 } = {}) {
  const way = motion.trigger === 'scroll' || motion.trigger === 'drag', total = way ? Math.max(1, motion.duration) : motion.totalDuration, shots = [];
  for (let i = 0; i < frames; i++) {
    const part = i / (frames - 1), ms = way ? total * part : Math.round(total * part);
    const [r] = await motor.render(design.context, { ids: [screen.id], scale, pageId: design.pageId, motion: { id: motion.id, ms } });
    shots.push({ label: way ? `%${Math.round(part * 100)}` : `${ms} ms`, bytes: r.bytes });
  }
  return sheet(shots.map((s) => ({ ...s, w: screen.w, h: screen.h })), scale);
}
