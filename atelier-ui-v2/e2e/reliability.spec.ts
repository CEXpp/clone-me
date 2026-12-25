import { readFile } from "node:fs/promises";
import { expect, test } from "@playwright/test";

test("短屏提问入口首屏可见，空库没有无依据的默认题", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 640 });
  await page.route("**/api/public/profile", async (route) => {
    const response = await route.fetch();
    await route.fulfill({
      response,
      json: {
        ...(await response.json()),
        displayName: "",
        headline: "",
        quickQuestions: [],
        hasSearchableNotes: false,
      },
    });
  });
  await page.goto("/");
  await expect(
    page.getByText("暂无可检索的共享笔记", { exact: true }),
  ).toBeVisible();
  const input = page.getByLabel("快速提问", { exact: true });
  await expect(input).toBeInViewport({ ratio: 1 });
  await expect(
    page.getByRole("button", { name: "提问", exact: true }),
  ).toBeInViewport({ ratio: 1 });
  await page
    .getByRole("button", { name: /灵感花语/ })
    .first()
    .click();
  await expect(page.getByText("暂未设置快捷提问。").first()).toBeVisible();
  await expect(page.locator(".prompt-chip")).toHaveCount(0);
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBe(true);
});

test("停止共享遇到断网、响应丢失与并发编辑时保留服务器真值和本地草稿", async ({
  page,
  context,
}, info) => {
  test.skip(info.project.name !== "desktop", "同一会话打开两个标签页");
  test.setTimeout(90000);
  const auth = JSON.parse(
    await readFile(
      new URL("../../.cache/e2e-auth.json", import.meta.url),
      "utf8",
    ),
  );
  await page.goto("/#/admin/notes");
  await page.getByLabel("用户名", { exact: true }).fill(auth.username);
  await page.getByLabel("密码", { exact: true }).fill(auth.password);
  await page.getByRole("button", { name: "改用一次性恢复码" }).click();
  await page.getByLabel("一次性恢复码", { exact: true }).fill(auth.codes[5]);
  await page.getByRole("button", { name: /登录管理台/ }).click();
  await page
    .getByRole("button", { name: "新建笔记", exact: true })
    .first()
    .click();
  const title = page.getByLabel("笔记标题", { exact: true });
  const body = page.getByRole("textbox", { name: "笔记正文", exact: true });
  const options = page.getByLabel("页面选项", { exact: true });
  const shared = page.getByLabel("用于访客问答", { exact: true });
  const tag = page.getByText("已共享", { exact: true });
  const saved = page.getByText("已保存", { exact: true });
  await title.fill("共享网络测试");
  await body.fill("已公开正文");
  await options.click();
  await shared.click();
  await expect(tag).toBeVisible();
  await expect(saved).toBeVisible();

  const endpoint = "**/api/admin/notes/*/sharing";
  await page.route(endpoint, (route) => route.abort());
  await page.route("**/api/admin/notes/*", (route) => route.abort());
  await options.click();
  await shared.click();
  await expect(page.getByRole("alert")).toContainText("停止共享未确认");
  await expect(shared).toBeChecked();
  await expect(shared).toBeDisabled();
  await page.unroute("**/api/admin/notes/*");
  await page.evaluate(() => window.dispatchEvent(new Event("online")));
  await expect(page.getByRole("alert")).toContainText("服务器确认笔记仍在共享");
  await expect(tag).toBeVisible();
  await expect(shared).toBeEnabled();
  await page.unroute(endpoint);

  const writes: boolean[] = [];
  page.on("request", (r) => {
    if (r.method() === "PUT" && /\/api\/admin\/notes\/[^/]+$/.test(r.url()))
      writes.push(r.postDataJSON().knowledge);
  });
  await page.route(endpoint, async (route) => {
    const response = await route.fetch();
    expect(response.ok()).toBe(true);
    await route.abort();
  });
  await body.fill("停止共享后的私密草稿");
  await shared.click();
  await expect(page.getByRole("alert")).toContainText(
    "服务器确认笔记当前未共享",
  );
  await expect(tag).toHaveCount(0);
  await expect(shared).not.toBeChecked();
  await expect(saved).toBeVisible();
  expect(writes).toEqual([false]);
  await page.unroute(endpoint);
  await shared.click();
  await expect(tag).toBeVisible();

  const other = await context.newPage();
  await other.goto("/#/admin/notes");
  await other.getByText("共享网络测试", { exact: true }).click();
  const otherBody = other.getByRole("textbox", {
    name: "笔记正文",
    exact: true,
  });
  await expect(otherBody).toHaveText("停止共享后的私密草稿");
  await otherBody.fill("另一页面的更新");
  await expect(other.getByText("已保存", { exact: true })).toBeVisible();
  await options.click();
  await shared.click();
  await expect(page.getByRole("alert")).toContainText("版本已变化");
  await expect(tag).toBeVisible();
  await expect(body).toHaveText("停止共享后的私密草稿");
  await page.getByText("共享网络测试", { exact: true }).click();
  await expect(body).toHaveText("另一页面的更新");
  await other.getByLabel("页面选项", { exact: true }).click();
  await other.getByRole("button", { name: "移入回收站", exact: true }).click();
  await expect(other.getByText("已保存", { exact: true })).toBeVisible();
  await shared.click();
  await expect(page.getByRole("alert")).toContainText(
    "服务器确认笔记当前未共享",
  );
  await expect(shared).not.toBeChecked();
  await expect(shared).toBeDisabled();
  await expect(tag).toHaveCount(0);
  await other.close();

  let catalogReads = 0;
  page.on("request", (r) => {
    if (r.url().includes("/api/admin/notes?query=")) catalogReads++;
  });
  await page.locator('input[type="file"][multiple]').setInputFiles([
    {
      name: "第一篇.txt",
      mimeType: "text/plain",
      buffer: Buffer.from("第一份"),
    },
    {
      name: "不支持.exe",
      mimeType: "application/octet-stream",
      buffer: Buffer.from("bad"),
    },
    {
      name: "第二篇.md",
      mimeType: "text/markdown",
      buffer: Buffer.from("- [x] 导入已完成"),
    },
  ]);
  await expect(page.getByRole("alert")).toContainText("已导入 2 篇");
  await expect(title).toHaveValue("第二篇.md");
  await expect(body.locator('input[type="checkbox"]')).toBeChecked();
  expect(catalogReads).toBe(1);
});
