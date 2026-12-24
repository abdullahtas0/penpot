import { test, expect } from "@playwright/test";
import { readFile } from "node:fs/promises";
import { ViewerPage } from "../pages/ViewerPage";

const fileId = "ce200000-0000-0000-0000-000000000001";
const pageId = "ce200000-0000-0000-0000-000000000002";

const image = "ce200000-0001-0000-0000-000000000003";
const button = "ce200000-0001-0000-0000-000000000006";
const panel = "ce200000-0001-0000-0000-000000000008";
const back = "ce200000-0002-0000-0000-000000000002";
const motionId = "ce200000-0003-0000-0000-000000000099";

const layer = (viewer, id) =>
  viewer.page.locator(
    `svg.main_ui_viewer_interactions__not-fixed [id='shape-${id}']`,
  );

const uuid = (id) => `~u${id}`;

const keywords = (values) =>
  Object.fromEntries(
    Object.entries(values).map(([key, value]) => [
      `~:${key}`,
      typeof value === "string" ? `~:${value}` : value,
    ]),
  );

// The same file with a drag of 160 pixels in one of its layers
const openWithDrag = async (page, id, drag = {}, targets = null) => {
  const viewer = new ViewerPage(page);
  await viewer.setupLoggedInUser();
  await viewer.setupFileWithMotions();
  const file = await readFile(
    "playwright/data/viewer/get-file-fragment-motion.json",
    "utf8",
  );
  const data = JSON.parse(file);
  const axis = drag.axis ?? "x";
  data["~:data"]["~:objects"][uuid(id)]["~#shape"]["~:motions"] = [
    {
      "~:id": uuid(motionId),
      "~:trigger": "~:drag",
      "~:duration": 350,
      "~:delay": 0,
      "~:easing": { "~:type": "~:spring", "~:bounce": 0.2 },
      "~:origin": "~:center",
      "~:drag": keywords({
        axis,
        distance: 160,
        ...(drag.snaps ? {} : { release: "back" }),
        ...drag,
      }),
      "~:targets": (
        targets ?? [{ shape: id, end: { [axis]: drag.distance ?? 160 } }]
      ).map(({ shape, end }) => ({
        "~:shape": uuid(shape),
        "~:steps": [{ "~:at": 1, ...keywords(end) }],
      })),
    },
  ];
  await page.route(/get-file-fragment\?/, (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/transit+json",
      body: JSON.stringify(data),
    }),
  );
  await viewer.goToViewer({ fileId, pageId });
  await expect(layer(viewer, id)).toBeAttached();
  return viewer;
};

const read = (viewer, id) =>
  layer(viewer, id)
    .locator("> [data-motion='drag']")
    .last()
    .evaluate((node) => {
      const matrix = new DOMMatrix(getComputedStyle(node).transform);
      const angle = (Math.atan2(matrix.b, matrix.a) * 180) / Math.PI;
      // The rotation is around the center, that it doesn't move
      const box = node.getBBox();
      const center = new DOMPoint(
        box.x + box.width / 2,
        box.y + box.height / 2,
      ).matrixTransform(matrix);
      return {
        x: center.x - box.x - box.width / 2,
        y: center.y - box.y - box.height / 2,
        angle,
      };
    });

const place = async (viewer, id) => {
  const box = await layer(viewer, id).locator(".fills").first().boundingBox();
  return { x: box.x + 10, y: box.y + 10 };
};

// Take the layer some pixels away, without releasing it
const take = async (viewer, id, x, y = 0) => {
  const { mouse } = viewer.page;
  const start = await place(viewer, id);
  await mouse.move(start.x, start.y);
  await mouse.down();
  await mouse.move(start.x + x, start.y + y, { steps: 6 });
};

// More than what the velocity remembers
const wait = (viewer) => viewer.page.waitForTimeout(200);

test.beforeEach(async ({ page }) => {
  await ViewerPage.init(page);
});

test("A layer goes with the pointer and then back", async ({ page }) => {
  const viewer = await openWithDrag(page, panel);
  await take(viewer, panel, 80);
  expect((await read(viewer, panel)).x).toBeCloseTo(80, 1);
  expect((await read(viewer, panel)).y).toBeCloseTo(0, 1);

  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(0, 3);
});

test("A layer that did more than the half stays", async ({ page }) => {
  const viewer = await openWithDrag(page, panel, { release: "stay" });
  await take(viewer, panel, 70);
  await wait(viewer);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(0, 3);

  await take(viewer, panel, 90);
  await wait(viewer);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(160, 3);

  // From there it can come back
  await take(viewer, panel, -120);
  expect((await read(viewer, panel)).x).toBeCloseTo(40, 1);
  await wait(viewer);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(0, 3);
});

test("A layer that is thrown goes to the end before the half", async ({
  page,
}) => {
  const viewer = await openWithDrag(page, panel, { release: "stay" });
  await take(viewer, panel, 60);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(160, 3);
});

test("A layer stops in the nearest place", async ({ page }) => {
  const viewer = await openWithDrag(page, panel, {
    axis: "y",
    distance: -200,
    snaps: [0, 0.5, 1],
  });
  await take(viewer, panel, 0, -80);
  await wait(viewer);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).y)
    .toBeCloseTo(-100, 3);
});

test("A layer is held out of its ends", async ({ page }) => {
  const viewer = await openWithDrag(page, panel);
  await take(viewer, panel, 184);
  // 0.15 of the way more is only 0.0948
  expect((await read(viewer, panel)).x).toBeCloseTo(160 * 1.0948, 1);
  await page.mouse.up();
});

test("A layer that is going to its place can be taken again", async ({
  page,
}) => {
  const viewer = await openWithDrag(page, panel, { release: "stay" });
  await take(viewer, panel, 150);
  await wait(viewer);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(160, 3);

  // It goes back, and before it arrives it's pressed
  await take(viewer, panel, -100);
  await wait(viewer);
  const stopped = await page.evaluate(async () => {
    const node = document.querySelector("[data-motion-drag] > [data-motion]");
    const left = () => new DOMMatrix(getComputedStyle(node).transform).e;
    const send = (type, target) =>
      target.dispatchEvent(
        new PointerEvent(type, {
          bubbles: true,
          pointerId: 1,
          button: 0,
          clientX: 0,
          clientY: 0,
        }),
      );
    send("pointerup", document.body);
    const start = left();
    while (Math.abs(left() - start) < 5) {
      await new Promise(requestAnimationFrame);
    }
    send("pointerdown", node);
    const first = left();
    await new Promise((resolve) => setTimeout(resolve, 200));
    return [first, left()];
  });
  expect(stopped[1]).toBe(stopped[0]);
  expect(stopped[0]).toBeGreaterThan(1);

  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, panel)).x)
    .toBeCloseTo(0, 3);
});

test("A layer can move others while it's dragged", async ({ page }) => {
  const viewer = await openWithDrag(page, panel, {}, [
    { shape: panel, end: { x: 160, rotate: 12 } },
    { shape: image, end: { y: -40 } },
  ]);
  await take(viewer, panel, 80);
  const dragged = await read(viewer, panel);
  expect(dragged.x).toBeCloseTo(80, 0);
  expect(dragged.angle).toBeCloseTo(6, 1);
  expect((await read(viewer, image)).y).toBeCloseTo(-20, 1);
  await page.mouse.up();
});

test("The other direction doesn't move the layer", async ({ page }) => {
  const viewer = await openWithDrag(page, panel);
  await take(viewer, panel, 10, 80);
  expect((await read(viewer, panel)).x).toBe(0);
  await page.mouse.up();
});

test("A drag is not a click", async ({ page }) => {
  const viewer = await openWithDrag(page, button);
  await take(viewer, button, 80);
  await page.mouse.up();
  await expect
    .poll(async () => (await read(viewer, button)).x)
    .toBeCloseTo(0, 3);
  await expect(page).not.toHaveURL(/index=1/);

  await take(viewer, button, 4);
  await page.mouse.up();
  await expect(layer(viewer, back)).toBeVisible();
});

test("The keyboard does the drag", async ({ page }) => {
  const viewer = await openWithDrag(page, panel, { snaps: [0, 0.5, 1] });
  await layer(viewer, panel).focus();
  for (const x of [80, 160, 0]) {
    await page.keyboard.press("Enter");
    await expect
      .poll(async () => (await read(viewer, panel)).x)
      .toBeCloseTo(x, 3);
  }
});

test("With less motion a released layer is in its place at once", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  const viewer = await openWithDrag(page, panel);
  await take(viewer, panel, 80);
  expect((await read(viewer, panel)).x).toBeCloseTo(80, 1);
  await page.mouse.up();
  expect((await read(viewer, panel)).x).toBe(0);
});

test("A capture follows a gesture and what comes after it", async ({
  page,
}) => {
  await page.addInitScript(() => {
    globalThis.penpotMotionCapture = {};
  });
  await openWithDrag(page, panel, { release: "stay" });
  await page.waitForFunction(() => globalThis.penpotMotionCapture.start);
  const seek = (at) =>
    page.evaluate(
      ([id, at]) => {
        const capture = globalThis.penpotMotionCapture;
        capture.start(id);
        return capture.seek(id, at)[0].values.x;
      },
      [motionId, at],
    );
  expect(await seek(0.5)).toBeCloseTo(80, 1);

  await page.evaluate(() => {
    globalThis.penpotMotionCapture.gesture = [{ t: 200, distance: 100 }];
  });
  expect(await seek(100)).toBeCloseTo(50, 1);
  expect(await seek(200)).toBeCloseTo(100, 1);
  expect(await seek(3000)).toBeCloseTo(160, 1);
});

test("The exported code drags the same", async ({ page, context }) => {
  await context.grantPermissions(["clipboard-read", "clipboard-write"]);
  await page.setViewportSize({ width: 1000, height: 800 });
  const viewer = await openWithDrag(page, panel, { release: "stay" }, [
    { shape: panel, end: { x: 160, rotate: 12 } },
    { shape: image, end: { y: -40, opacity: 0.5 } },
  ]);
  await viewer.showCode();
  await page.getByRole("combobox", { name: "Switch inspect tab" }).click();
  await page.getByRole("option", { name: "Code" }).click();
  await page.getByRole("button", { name: "Copy all code" }).click();
  await expect
    .poll(() => page.evaluate(() => navigator.clipboard.readText()))
    .toContain("<script>");
  const code = await page.evaluate(() => navigator.clipboard.readText());

  // An empty page of any browser
  const site = await context.newPage();
  const errors = [];
  site.on("pageerror", (error) => errors.push(error.message));
  site.on("console", (message) => {
    if (message.type() === "error") errors.push(message.text());
  });
  await site.setViewportSize({ width: 1000, height: 800 });
  await site.setContent(code);
  const element = (id) => site.locator(`[class$="${id.slice(-12)}"]`).first();
  const values = (id) =>
    element(id).evaluate((node) => {
      const { translate, rotate, opacity } = getComputedStyle(node);
      const [x, y] = translate === "none" ? [0, 0] : translate.split(" ");
      return {
        x: parseFloat(x),
        y: parseFloat(y ?? 0),
        rotate: parseFloat(rotate) || 0,
        opacity: Number(opacity),
      };
    });
  const pull = async (x) => {
    const box = await element(panel).boundingBox();
    const start = [box.x + 30, box.y + box.height / 2];
    await site.mouse.move(...start);
    await site.mouse.down();
    await site.mouse.move(start[0] + x, start[1], { steps: 6 });
  };
  const rest = () => site.waitForTimeout(200);
  const settled = (x) =>
    expect.poll(async () => (await values(panel)).x).toBeCloseTo(x, 3);

  await pull(72);
  expect((await values(panel)).x).toBeCloseTo(72, 2);
  expect((await values(panel)).rotate).toBeCloseTo(5.4, 2);
  expect((await values(image)).y).toBeCloseTo(-18, 2);
  expect((await values(image)).opacity).toBeCloseTo(0.775, 2);
  await rest();
  await site.mouse.up();
  await settled(0);

  // Out of the end it's held, the same as in the preview
  await pull(184);
  expect((await values(panel)).x).toBeCloseTo(160 * 1.0948, 1);
  await rest();
  await site.mouse.up();
  await settled(160);

  await pull(-120);
  await rest();
  await site.mouse.up();
  await settled(0);

  // Thrown before the half
  await pull(60);
  await site.mouse.up();
  await settled(160);

  await element(panel).focus();
  await site.keyboard.press("Enter");
  await settled(0);
  expect(errors).toEqual([]);

  // It goes with the pointer, but nothing moves by itself
  await site.emulateMedia({ reducedMotion: "reduce" });
  await pull(100);
  expect((await values(panel)).x).toBeCloseTo(100, 2);
  await rest();
  await site.mouse.up();
  expect((await values(panel)).x).toBeCloseTo(160, 3);

  // With a finger: along the drag and in the other direction
  await site.emulateMedia({ reducedMotion: "no-preference" });
  await site.setContent(code);
  const client = await context.newCDPSession(site);
  await client.send("Emulation.setTouchEmulationEnabled", { enabled: true });
  const swipe = async (dx, dy) => {
    const box = await element(panel).boundingBox();
    const [x, y] = [box.x + 30, box.y + 50];
    const touch = (type, touchPoints) =>
      client.send("Input.dispatchTouchEvent", { type, touchPoints });
    await touch("touchStart", [{ x, y }]);
    for (const part of [0.1, 0.3, 0.6, 1]) {
      await touch("touchMove", [{ x: x + dx * part, y: y + dy * part }]);
    }
    return () => touch("touchEnd", []);
  };
  let up = await swipe(4, -120);
  await expect
    .poll(() => site.evaluate(() => window.scrollY))
    .toBeGreaterThan(40);
  expect((await values(panel)).x).toBe(0);
  await up();
  await site.evaluate(() => window.scrollTo(0, 0));
  up = await swipe(100, 4);
  await expect.poll(async () => (await values(panel)).x).toBeCloseTo(100, 0);
  await up();
  await settled(160);
  expect(errors).toEqual([]);
});

test.describe("With a finger", () => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 700 } });

  const swipe = async (viewer, id, dx, dy) => {
    const client = await viewer.page.context().newCDPSession(viewer.page);
    const { x, y } = await place(viewer, id);
    const touch = (type, part) =>
      client.send("Input.dispatchTouchEvent", {
        type,
        touchPoints:
          part === null ? [] : [{ x: x + dx * part, y: y + dy * part }],
      });
    await touch("touchStart", 0);
    for (const part of [0.1, 0.3, 0.6, 1]) await touch("touchMove", part);
    return () => touch("touchEnd", null);
  };

  const getScroll = (page) =>
    page.locator("#viewer-section").evaluate((node) => node.scrollTop);

  test("The layer goes with it", async ({ page }) => {
    const viewer = await openWithDrag(page, panel);
    const up = await swipe(viewer, panel, 80, 6);
    // The board is as wide as the screen
    await expect
      .poll(async () => (await read(viewer, panel)).x)
      .toBeCloseTo(80 / (390 / 400), 0);
    expect(await getScroll(page)).toBe(0);
    await up();
    await expect
      .poll(async () => (await read(viewer, panel)).x)
      .toBeCloseTo(0, 3);
  });

  test("The page scrolls in the other direction", async ({ page }) => {
    const viewer = await openWithDrag(page, panel);
    const up = await swipe(viewer, panel, 6, -120);
    await expect.poll(() => getScroll(page)).toBeGreaterThan(40);
    expect((await read(viewer, panel)).x).toBe(0);
    await up();
  });

  test("A vertical drag takes the place of the scroll", async ({ page }) => {
    const viewer = await openWithDrag(page, panel, {
      axis: "y",
      distance: -200,
    });
    const up = await swipe(viewer, panel, 0, -100);
    await expect
      .poll(async () => (await read(viewer, panel)).y)
      .toBeLessThan(-90);
    expect(await getScroll(page)).toBe(0);
    await up();
  });
});
