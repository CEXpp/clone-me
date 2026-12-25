import { readFile } from "node:fs/promises";
import { expect, test } from "@playwright/test";

test("切换笔记隔离撤销历史，同篇仍可撤销和重做", async ({ page }, info) => {
  test.skip(info.project.name !== "desktop", "桌面键盘快捷键");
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
  await page.getByLabel("一次性恢复码", { exact: true }).fill(auth.codes[4]);
  await page.getByRole("button", { name: /登录管理台/ }).click();

  const title = page.getByLabel("笔记标题", { exact: true });
  const body = page.getByRole("textbox", { name: "笔记正文", exact: true });
  const saved = page.getByText("已保存", { exact: true });
  async function createNote(name: string, text: string) {
    await page
      .getByRole("button", { name: "新建笔记", exact: true })
      .first()
      .click();
    await expect(title).toHaveValue("未命名笔记");
    await title.fill(name);
    await body.fill(text);
    await expect(saved).toBeVisible();
    await expect(page.getByText(name, { exact: true })).toBeVisible();
  }
  async function openNote(name: string, text: string) {
    await page.getByText(name, { exact: true }).click();
    await expect(title).toHaveValue(name);
    await expect(body).toHaveText(text);
  }
  await createNote("撤销甲", "苹果");
  await createNote("撤销乙", "香蕉");
  await openNote("撤销甲", "苹果");
  // 避开编辑器连续操作的默认合并时间，模拟读完甲再点乙。
  await page.waitForTimeout(750);
  await openNote("撤销乙", "香蕉");
  await body.press("Control+z");
  expect(await body.innerText()).toBe("香蕉");
  // 切换时会等待可能排队的保存，再从服务端重新打开。
  await openNote("撤销甲", "苹果");
  await openNote("撤销乙", "香蕉");

  await body.press("End");
  await body.press("x");
  await expect(body).toHaveText("香蕉x");
  await body.press("Control+z");
  await expect(body).toHaveText("香蕉");
  await body.press("Control+y");
  await expect(body).toHaveText("香蕉x");
  await body.press("Control+z");
  await openNote("撤销甲", "苹果");
  await body.press("Control+z");
  await body.press("Control+y");
  expect(await body.innerText()).toBe("苹果");
  await page.reload();
  await openNote("撤销乙", "香蕉");
});
