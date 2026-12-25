import test from 'node:test';
import assert from 'node:assert/strict';
import { normalize, parseSvg } from '../src/svg.mjs';
test('göreli, yay ve kısa komutlar mutlak M L C Z olur', () => {
  const { d, box } = normalize('m1 1h4v4a2 2 0 0 1-2 2z'); assert.match(d, /^[MLCZ\d. -]+$/); assert.deepEqual([box.x, box.y, box.w], [1, 1, 4]);
});
test('dönüşümler içten dışa uygulanır', () => {
  const [p] = parseSvg('<svg viewBox="0 0 10 10"><g transform="translate(5 0)"><path transform="scale(2)" d="M1 1L2 2"/></g></svg>').paths;
  assert.equal(normalize(p.d, p.transforms).d, 'M7 2L9 4');
});
test('miras, stil özelliği ve currentColor', () => {
  const [p] = parseSvg('<svg viewBox="0 0 10 10" fill="none" stroke="currentColor"><path style="stroke-width:3" d="M0 0L5 5"/></svg>').paths;
  assert.deepEqual([p.fill, p.stroke, p.strokeWidth], [null, 'currentColor', 3]);
});
test('desteklenmeyen öğe sessizce atlanmaz', () => {
  assert.throws(() => parseSvg('<svg><text>a</text></svg>'), /yazi\(\)/); assert.throws(() => parseSvg('<svg><path mask="url(#a)" d="M0 0L1 1"/></svg>'), /mask/); assert.throws(() => parseSvg('<svg><g></svg>'), /bozuk/);
});
