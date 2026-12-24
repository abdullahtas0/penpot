import { readFile } from "node:fs/promises";
import { test, expect } from "@playwright/test";
import { ViewerPage } from "../pages/ViewerPage";

const fileId = "ce200000-0000-0000-0000-000000000001";
const pageId = "ce200000-0000-0000-0000-000000000002";
const start = "ce200000-0001-0000-0000-000000000001";
const image = "ce200000-0001-0000-0000-000000000003";
const late = "ce200000-0001-0000-0000-000000000012";
const depth = "ce200000-0001-0000-0000-000000000014";

const layer = (page, id) =>
  page.locator(`svg.main_ui_viewer_interactions__not-fixed [id='shape-${id}']`);

const moved = (page, id, kind) =>
  layer(page, id).locator(`> [data-motion='${kind}']`);

const matrix = (locator) =>
  locator.evaluate((node) => {
    const { a, f } = new DOMMatrix(getComputedStyle(node).transform);
    return { scale: a, y: f };
  });

const section = (page) => page.locator("#viewer-section");

// The layers that go out of the board are not part of its size
const background = (page) =>
  layer(page, start).locator(".frame-background").first();

const frame = (page) => page.getByTestId("viewer-device-frame");

// The board is as wide as the phone, and longer than its screen
const openBoard = async (page) => {
  const viewer = new ViewerPage(page);
  await viewer.setupLoggedInUser();
  await viewer.setupFileWithMotions();
  const data = JSON.parse(
    await readFile("playwright/data/viewer/get-file-fragment-motion.json"),
  );
  const shape = data["~:data"]["~:objects"][`~u${start}`]["~#shape"];
  shape["~:width"] = 390;
  shape["~:selrect"]["~#rect"]["~:width"] = 390;
  shape["~:selrect"]["~#rect"]["~:x2"] = 390;
  shape["~:points"][1]["~#point"]["~:x"] = 390;
  shape["~:points"][2]["~#point"]["~:x"] = 390;
  await page.route(/get-file-fragment/, (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/transit+json",
      body: JSON.stringify(data),
    }),
  );
  await viewer.goToViewer({ fileId, pageId });
  await expect(layer(page, image)).toBeAttached();
};

const chooseDevice = async (page, current, name) => {
  await page.getByRole("button", { name: current, exact: true }).click();
  await page.getByRole("menuitemradio", { name }).click();
};

test.beforeEach(async ({ page }) => {
  await ViewerPage.init(page);
});

test.describe("With a big window", () => {
  test.use({ viewport: { width: 1440, height: 1000 } });

  test("The board plays in the screen of a phone with its real size", async ({
    page,
  }) => {
    await openBoard(page);
    await expect(frame(page)).toHaveCount(0);

    await chooseDevice(page, "Device", "Phone 390 × 844");
    await expect(frame(page)).toBeVisible();
    await expect(section(page)).toHaveCSS("width", "390px");
    await expect(section(page)).toHaveCSS("height", "844px");
    await expect(page).toHaveURL(/device=phone(&|$)/);

    // The board takes all the width, without a bar to scroll it
    const board = await background(page).boundingBox();
    const screen = await section(page).boundingBox();
    expect(board.x).toBeCloseTo(screen.x, 0);
    expect(board.y).toBeCloseTo(screen.y, 0);
    expect(board.width).toBeCloseTo(390, 0);
  });

  test("The device is kept in the address", async ({ page }) => {
    await openBoard(page);
    await chooseDevice(page, "Device", "Tablet");
    await expect(page).toHaveURL(/device=tablet/);
    await page.reload();
    await expect(frame(page)).toBeVisible();

    await chooseDevice(page, "Tablet", "No device");
    await expect(frame(page)).toHaveCount(0);
    await expect(page).not.toHaveURL(/device=/);
    await expect(section(page)).toHaveCSS("width", "1440px");
  });

  test("The device is always whole in the window", async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 600 });
    await openBoard(page);
    await chooseDevice(page, "Device", "Phone 390 × 844");
    const box = await frame(page).boundingBox();
    expect(box.y).toBeGreaterThanOrEqual(48);
    expect(box.y + box.height).toBeLessThanOrEqual(600);
    // The screen is smaller, but it shows the same part of the board
    const { width, height } = await section(page).boundingBox();
    expect(height / width).toBeCloseTo(844 / 390, 2);
  });

  test("The buttons to change the board are out of the device", async ({
    page,
  }) => {
    await openBoard(page);
    await chooseDevice(page, "Device", "Phone 390 × 844");
    await page.getByRole("button", { name: "Next" }).click();
    await expect(page).toHaveURL(/index=1/);
    await expect(frame(page)).toBeVisible();
    await page.getByRole("button", { name: "Go to the first board" }).click();
    await expect(page).toHaveURL(/index=0/);
  });

  test("The frame doesn't take the clicks nor the scroll", async ({ page }) => {
    await openBoard(page);
    await chooseDevice(page, "Device", "Phone 390 × 844");
    const screen = await section(page).boundingBox();

    await page.mouse.move(screen.x + 60, screen.y + 180);
    await expect
      .poll(async () => (await matrix(moved(page, image, "state"))).scale)
      .toBeGreaterThan(1.01);

    // A point of the board that is out of the screen doesn't show the layer
    await expect(moved(page, late, "appear")).toHaveCSS("opacity", "0");
    await page.mouse.wheel(0, 900);
    await expect
      .poll(() => section(page).evaluate((node) => node.scrollTop))
      .toBe(900);
    await expect(moved(page, late, "appear")).toHaveCSS("opacity", "1");
  });

  test("The motions with the scroll take the device as the window", async ({
    page,
  }) => {
    await openBoard(page);
    await chooseDevice(page, "Device", "Phone 390 × 844");
    await expect(section(page)).toHaveCSS("height", "844px");

    // In the middle of the screen the layer is where it was drawn
    await section(page).evaluate((node) => (node.scrollTop = 850 - 422));
    await expect
      .poll(async () =>
        Math.abs((await matrix(moved(page, depth, "scroll"))).y),
      )
      .toBeLessThan(0.5);
  });
});

test.describe("With a phone", () => {
  test.use({
    viewport: { width: 360, height: 740 },
    screen: { width: 360, height: 740 },
    isMobile: true,
    hasTouch: true,
  });

  test("The board takes all the screen", async ({ page }) => {
    await openBoard(page);
    await expect(page.locator("header")).toBeHidden();
    await expect(frame(page)).toHaveCount(0);
    expect(await page.evaluate(() => window.innerWidth)).toBe(360);

    await expect
      .poll(async () =>
        Math.round((await background(page).boundingBox()).width),
      )
      .toBe(360);
    await expect(section(page)).toHaveCSS("height", "740px");
    const box = await section(page).boundingBox();
    expect(box.y).toBeCloseTo(0, 0);
  });
});
