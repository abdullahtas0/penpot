import { expect, expectReject } from '../framework/expect';
import { describe, test } from '../framework/registry';
import type { Board, Motion, Rectangle } from '@penpot/plugin-types';
import type { TestContext } from '../framework/types';

// Motions are written as a whole list of plain objects and address their
// targets by id, so every layer is self-provisioned on the scratch board.

function rect(ctx: TestContext): Rectangle {
  const r = ctx.penpot.createRectangle();
  ctx.board.appendChild(r);
  return r;
}

function board(ctx: TestContext): Board {
  const b = ctx.penpot.createBoard();
  ctx.board.appendChild(b);
  return b;
}

function appear(shape: string): Motion {
  return {
    trigger: 'appear',
    targets: [{ shape, steps: [{ at: 0, y: 48, opacity: 0 }] }],
  };
}

describe('Motions', () => {
  test('a shape has no motions by default', (ctx) => {
    expect(rect(ctx).motions).toEqual([]);
  });

  test('motions round-trip with their usual values', (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];

    expect(r.motions).toHaveLength(1);
    const [motion] = r.motions;
    expect(motion.trigger).toBe('appear');
    expect(motion.duration).toBe(600);
    expect(motion.delay).toBe(0);
    expect(motion.easing).toBe('ease-out');
    expect(motion.origin).toBe('center');
    expect(typeof motion.id).toBe('string');
    expect(motion.targets[0].shape).toBe(r.id);
    expect(motion.targets[0].steps).toEqual([{ at: 0, y: 48, opacity: 0 }]);
  });

  test('a spring round-trips', (ctx) => {
    const r = rect(ctx);
    r.motions = [{ ...appear(r.id), easing: { type: 'spring', bounce: 0.3 } }];
    expect(r.motions[0].easing).toEqual({ type: 'spring', bounce: 0.3 });
  });

  test('a cubic bezier round-trips', (ctx) => {
    const r = rect(ctx);
    r.motions = [{ ...appear(r.id), easing: [0.4, 0, 0.2, 1] }];
    expect(r.motions[0].easing).toEqual([0.4, 0, 0.2, 1]);
  });

  test('the look of a hover round-trips', (ctx) => {
    const r = rect(ctx);
    r.motions = [
      {
        trigger: 'hover',
        targets: [
          {
            shape: r.id,
            steps: [{ at: 1, scale: 1.05 }],
            look: {
              fills: [{ fillColor: '#ff0000', fillOpacity: 1 }],
              shadow: [
                {
                  offsetY: 12,
                  blur: 24,
                  color: { color: '#000000', opacity: 0.2 },
                },
              ],
              r1: 8,
            },
          },
        ],
      },
    ];
    const look = r.motions[0].targets[0].look;
    expect(look?.fills?.[0].fillColor).toBe('#ff0000');
    expect(look?.shadow?.[0].offsetY).toBe(12);
    expect(look?.r1).toBe(8);
  });

  test('the read motions can be written again', (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];
    const before = r.motions;
    r.motions = before;
    expect(r.motions).toEqual(before);
  });

  test('null removes the motions', (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];
    r.motions = null;
    expect(r.motions).toEqual([]);
  });

  test('an empty list removes the motions', (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];
    r.motions = [];
    expect(r.motions).toEqual([]);
  });

  test('an unknown trigger is rejected', (ctx) => {
    const r = rect(ctx);
    expect(() => {
      r.motions = [{ ...appear(r.id), trigger: 'click' as 'hover' }];
    }).toThrow('trigger');
  });

  test('a bounce out of its limits is rejected', (ctx) => {
    const r = rect(ctx);
    expect(() => {
      r.motions = [{ ...appear(r.id), easing: { type: 'spring', bounce: 2 } }];
    }).toThrow('easing');
  });

  test('a spring is rejected in a scroll', (ctx) => {
    const r = rect(ctx);
    expect(() => {
      r.motions = [
        {
          ...appear(r.id),
          trigger: 'scroll',
          easing: { type: 'spring', bounce: 0.3 },
        },
      ];
    }).toThrow();
  });

  test('a target that does not exist is rejected', (ctx) => {
    const r = rect(ctx);
    expect(() => {
      r.motions = [appear('00000000-0000-0000-0000-00000000abcd')];
    }).toThrow('there is no layer');
  });

  test('a target outside of the board is rejected', (ctx) => {
    const r = rect(ctx);
    const outside = ctx.penpot.createRectangle();
    try {
      expect(() => {
        r.motions = [appear(outside.id)];
      }).toThrow('same board');
    } finally {
      outside.remove();
    }
  });

  test('writing in a removed shape throws', (ctx) => {
    const r = rect(ctx);
    const id = r.id;
    r.remove();
    expect(() => {
      r.motions = [appear(id)];
    }).toThrow('Shape not found');
  });

  test('a preset adds its motion', (ctx) => {
    const r = rect(ctx);
    const motion = r.addMotionPreset('pop-in', { delay: 100, bounce: 0.2 });
    expect(motion.delay).toBe(100);
    expect(motion.easing).toEqual({ type: 'spring', bounce: 0.2 });
    expect(r.motions).toEqual([motion]);
  });

  test('a marquee is only for boards', (ctx) => {
    expect(() => rect(ctx).addMotionPreset('marquee')).toThrow('boards');
    const b = board(ctx);
    b.addMotionPreset('marquee');
    expect(b.motions[0].marquee?.hoverSpeed).toBe(0);
  });

  test('an unknown preset says the ones that exist', (ctx) => {
    expect(() => rect(ctx).addMotionPreset('jump' as 'lift')).toThrow(
      'fade-up',
    );
  });

  test('an unknown option of a preset is rejected', (ctx) => {
    const options = { speed: 3 } as object;
    expect(() => rect(ctx).addMotionPreset('lift', options)).toThrow(
      'duration',
    );
  });

  test('a drag takes the usual values for what it does not say', (ctx) => {
    const r = rect(ctx);
    r.motions = [
      {
        trigger: 'drag',
        haptic: 'light',
        drag: { axis: 'y', snaps: [0, 0.5, 1] },
        targets: [{ shape: r.id, steps: [{ at: 1, y: 160 }] }],
      },
    ];
    expect(r.motions[0].drag).toEqual({
      axis: 'y',
      distance: 160,
      snaps: [0, 0.5, 1],
    });
    expect(r.motions[0].haptic).toBe('light');
    expect(r.motions[0].easing).toEqual({ type: 'spring', bounce: 0.2 });
    expect(r.getMotionSpec()?.motions[0].drag?.distance).toBe(160);
  });

  test('exportMotion rejects a motion that the shape does not have', async (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];
    await expectReject(
      () => r.exportMotion({ motionId: ctx.board.id }),
      /doesn't have the motion/,
    );
  });

  test('exportMotion rejects moments out of range', async (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];
    await expectReject(() => r.exportMotion({ moments: [] }), /from 1 to 8/);
    await expectReject(() => r.exportMotion({ moments: [-1] }), /from 0 to/);
  });

  test('exportMotion rejects a gesture that nobody can do', async (ctx) => {
    const r = rect(ctx);
    r.motions = [appear(r.id)];
    await expectReject(
      () => r.exportMotion({ gesture: [{ t: 200, distance: 80 }] }),
      /Only a drag/,
    );
    r.motions = [
      {
        trigger: 'drag',
        drag: { axis: 'x', distance: 160, release: 'back' },
        targets: [{ shape: r.id, steps: [{ at: 1, x: 160 }] }],
      },
    ];
    await expectReject(() => r.exportMotion({ gesture: [] }), /from 1 to 100/);
    await expectReject(
      () =>
        r.exportMotion({
          gesture: [
            { t: 200, distance: 80 },
            { t: 100, distance: 90 },
          ],
        }),
      /later than the other/,
    );
    await expectReject(() => r.exportMotion({ moments: [2] }), /from 0 to 1/);
  });

  test('getMotionSpec has the motions of what is inside', (ctx) => {
    const b = board(ctx);
    expect(b.getMotionSpec()).toBeNull();
    const r = ctx.penpot.createRectangle();
    b.appendChild(r);
    r.motions = [appear(r.id)];
    const spec = b.getMotionSpec();
    expect(spec?.version).toBe(1);
    expect(spec?.motions).toHaveLength(1);
    expect(spec?.motions[0].ownerId).toBe(r.id);
    expect(spec?.motions[0].targets[0].id).toBe(r.id);
    expect(spec?.transitions).toEqual([]);
  });
});
