// Ekranın ölçü, renk ve yazı ağacı. Alan adları Penpot eklenti arayüzüyle aynı, konumlar ekrana göre.
import { shapeTree } from './motor.mjs';
const drop = (o) => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined && v !== null && !(Array.isArray(v) && !v.length)));
const r = (v) => Math.round(v * 100) / 100;
export function tree(design, screen) {
  const all = shapeTree(design.context, { pageId: design.pageId });
  const top = all[screen.id];
  const read = (id) => {
    const s = all[id], leaf = s.type === 'text' ? s.content.children[0].children[0].children[0] : null, runs = leaf && s.content.children[0].children.flatMap((p) => p.children);
    return drop({ id, name: s.name, type: s.type === 'frame' ? 'board' : s.type, x: r(s.selrect.x - top.selrect.x), y: r(s.selrect.y - top.selrect.y), width: r(s.selrect.width), height: r(s.selrect.height), rotation: s.rotation || undefined, opacity: s.opacity, tokens: s.appliedTokens,
      fills: leaf ? leaf.fills : s.fills, strokes: s.strokes, shadows: s.shadow?.map(({ id: _i, hidden: _h, ...x }) => x), blur: s.blur?.value, backgroundBlur: s.backgroundBlur?.value,
      borderRadius: s.r1 && s.r1 === s.r2 && s.r1 === s.r3 && s.r1 === s.r4 ? s.r1 : undefined, ...(s.r1 !== s.r2 || s.r1 !== s.r3 || s.r1 !== s.r4 ? { borderRadiusTopLeft: s.r1, borderRadiusTopRight: s.r2, borderRadiusBottomRight: s.r3, borderRadiusBottomLeft: s.r4 } : {}),
      ...(leaf ? { characters: s.content.children[0].children.map((p) => p.children.map((c) => c.text).join('')).join('\n'), fontFamily: leaf.fontFamily, fontSize: leaf.fontSize, fontWeight: leaf.fontWeight, fontStyle: leaf.fontStyle === 'italic' ? 'italic' : undefined, lineHeight: leaf.lineHeight, letterSpacing: leaf.letterSpacing === '0' ? undefined : leaf.letterSpacing, align: s.content.children[0].children[0].textAlign, ranges: runs.length > 1 && s.content.children[0].children.some((p) => p.children.length > 1) ? runs.map((c) => ({ text: c.text, fontFamily: c.fontFamily, fontWeight: c.fontWeight, fontSize: c.fontSize, fills: c.fills })) : undefined } : {}),
      ...(s.layout ? { flex: { dir: s.layoutFlexDir, rowGap: s.layoutGap.rowGap, columnGap: s.layoutGap.columnGap, alignItems: s.layoutAlignItems, justifyContent: s.layoutJustifyContent, topPadding: s.layoutPadding.p1, rightPadding: s.layoutPadding.p2, bottomPadding: s.layoutPadding.p3, leftPadding: s.layoutPadding.p4 } } : {}),
      component: s.componentId ? s.name : undefined, content: s.type === 'path' ? String(typeof s.content === 'string' ? s.content : '') || undefined : undefined,
      children: s.shapes && (s.layout ? [...s.shapes].reverse() : s.shapes).map(read) });
  };
  return read(screen.id);
}
