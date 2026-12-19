import { expect, test } from "@playwright/test";

test("首页按需预取，往返问答后桌面动效可恢复", async ({ page }, info) => {
  const paths: string[] = [];
  page.on("request", (r) => paths.push(new URL(r.url()).pathname));
  await page.goto("/#/");
  const video = page.locator("video[src*='hero-breathing']");
  await expect
    .poll(() => paths.some((path) => path.includes("chat-ambience")))
    .toBe(true);
  await page.waitForLoadState("networkidle");
  expect(paths.filter((path) => path.includes("easter-couple"))).toEqual([]);
  if (info.project.name === "mobile") {
    expect(paths.filter((path) => path.includes("/folio-"))).toEqual([]);
    await expect(video).toHaveCount(0);
    return;
  }
  await expect(video).toHaveCount(1);
  await page.locator('a[href="#/chat"]:visible').first().click();
  await expect(video).toHaveCount(0);
  await page.getByRole("link", { name: "返回首页", exact: true }).click();
  await expect(video).toHaveCount(1);
});

test("节省流量和减少动态效果均不挂载视频", async ({ page }, info) => {
  test.skip(info.project.name !== "desktop", "仅桌面有视频");
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/#/");
  await page.waitForLoadState("networkidle");
  await page.waitForTimeout(1200);
  await expect(page.locator("video")).toHaveCount(0);
  await page.emulateMedia({ reducedMotion: "no-preference" });
  await page.addInitScript(() =>
    Object.defineProperty(navigator, "connection", {
      value: { saveData: true },
    }),
  );
  await page.reload();
  await page.waitForLoadState("networkidle");
  await page.waitForTimeout(1200);
  await expect(page.locator("video")).toHaveCount(0);
  expect(
    await page.evaluate(() =>
      performance
        .getEntriesByType("resource")
        .some((e) => e.name.includes("chat-ambience")),
    ),
  ).toBe(false);
});
