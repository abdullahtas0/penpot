// PNG'leri gri zeminde yan yana, etiketli tek görsele dizer.
import * as motor from './motor.mjs';

export async function sheet(items, scale = 1) {
  const c = motor.createBuildContext(), gap = 24, r = Math.round, H = Math.max(...items.map((i) => r(i.h)));
  c.addFile({ name: 'pafta' }); c.addPage({ name: 'pafta' });
  const imgs = items.map((it, i) => c.getMediaAsImage(c.addFileMedia({ name: `${i}.png`, width: r(it.w * scale), height: r(it.h * scale) }, new Blob([it.bytes], { type: 'image/png' }))));
  c.addBoard({ name: 'pafta', x: 0, y: 0, width: gap + items.reduce((s, i) => s + r(i.w) + gap, 0), height: H + 40 + gap, fills: [{ fillColor: '#8a8f98', fillOpacity: 1 }] });
  const s = { fontId: 'sourcesanspro', fontFamily: 'sourcesanspro', fontVariantId: 'bold', fontWeight: '700', fontStyle: 'normal', fontSize: '18', lineHeight: '1.2', letterSpacing: '0', fills: [{ fillColor: '#ffffff', fillOpacity: 1 }] };
  let x = gap;
  items.forEach((it, i) => {
    c.addText({ name: 't', x, y: 8, width: r(it.w), height: 24, growType: 'fixed', content: { type: 'root', children: [{ type: 'paragraph-set', children: [{ type: 'paragraph', ...s, children: [{ ...s, text: it.label }] }] }] } });
    c.addRect({ name: `${i}`, x, y: 40, width: r(it.w), height: r(it.h), fills: [{ fillOpacity: 1, fillImage: imgs[i] }] }); x += r(it.w) + gap;
  });
  c.closeBoard();
  return (await motor.render(c, { scale }))[0].bytes;
}
