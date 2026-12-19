import { readFile } from "node:fs/promises";
import { expect, test } from "@playwright/test";

test("长笔记离线恢复、双标签冲突与目录更新", async ({
  page,
  context,
}, info) => {
  test.skip(info.project.name !== "desktop", "同一桌面会话打开两个标签页");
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
  await page.getByLabel("一次性恢复码", { exact: true }).fill(auth.codes[2]);
  await page.getByRole("button", { name: /登录管理台/ }).click();
  await page
    .getByRole("button", { name: "新建笔记", exact: true })
    .first()
    .click();
  const title = page.getByLabel("笔记标题", { exact: true });
  const body = page.getByRole("textbox", { name: "笔记正文", exact: true });
  await expect(title).toBeVisible();
  let reads = 0;
  page.on("request", (r) => {
    if (r.url().includes("/api/admin/notes?query=")) reads++;
  });
  await title.fill("独立保存测试");
  await body.fill("初稿");
  await expect(page.getByText("已保存", { exact: true })).toBeVisible();
  await expect(page.getByText("独立保存测试", { exact: true })).toBeVisible();
  expect(reads).toBe(0);
  const content = "离线草稿".repeat(5000);
  await page.route("**/api/admin/notes/*", (route) =>
    route.request().method() === "PUT" ? route.abort() : route.continue(),
  );
  await body.fill(content);
  await expect(page.getByRole("alert")).toContainText("网络连接中断");
  await expect
    .poll(() =>
      page.evaluate(
        () =>
          new Promise<number>((resolve, reject) => {
            const db = indexedDB.open("atelier-note-drafts");
            db.onsuccess = () => {
              const req = db.result
                .transaction("drafts")
                .objectStore("drafts")
                .count();
              req.onsuccess = () => {
                db.result.close();
                resolve(req.result);
              };
              req.onerror = () => reject(req.error);
            };
          }),
      ),
    )
    .toBeGreaterThan(0);
  await page.unroute("**/api/admin/notes/*");
  await page.close({ runBeforeUnload: false });
  const recovered = await context.newPage();
  recovered.on("dialog", (dialog) => dialog.accept());
  await recovered.goto("/#/admin/notes");
  await recovered.getByText("独立保存测试", { exact: true }).click();
  const recoveredBody = recovered.getByRole("textbox", {
    name: "笔记正文",
    exact: true,
  });
  await expect(recoveredBody).toHaveText(content);
  await recoveredBody.fill("恢复完成");
  await expect(recovered.getByText("已保存", { exact: true })).toBeVisible();
  const other = await context.newPage();
  await other.goto("/#/admin/notes");
  await other.getByText("独立保存测试", { exact: true }).click();
  const otherBody = other.getByRole("textbox", {
    name: "笔记正文",
    exact: true,
  });
  await expect(otherBody).toHaveText("恢复完成");
  await recoveredBody.fill("服务器新版本");
  await expect(recovered.getByText("已保存", { exact: true })).toBeVisible();
  await otherBody.fill("保留本地冲突稿");
  await expect(other.getByRole("alert")).toContainText("其他页面修改");
  await expect(otherBody).toHaveText("保留本地冲突稿");
  await other.close({ runBeforeUnload: false });
  await recovered.reload();
  await recovered.getByText("独立保存测试", { exact: true }).click();
  await expect(recoveredBody).toHaveText("服务器新版本");
  await recovered.getByText("查看本机旧草稿").click();
  await expect(recovered.getByLabel("本机旧草稿", { exact: true })).toHaveValue(
    /保留本地冲突稿/,
  );
});
