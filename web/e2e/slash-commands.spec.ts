// YPJ-645(spec 0391):Slash 命令面板 e2e——`/` 触发、键盘执行、无命中、Esc 关闭。
// 引擎判定分支在单测(slashCommands.test.ts)已全覆盖,此处走用户主路径。
import { expect, test } from "./support/fixtures";
import { apiCreateItem } from "./support/helpers";

const editor = (page: import("@playwright/test").Page) =>
  page.locator(".ProseMirror.yz-desc-editor");

test("键入 `/` → 面板选「标题」→ Enter → h2 落编辑器(真键盘路径)", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "645 Slash 引擎", {
    description: "",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();

  await page.keyboard.type("/");
  const menu = page.getByTestId("slash-menu");
  await expect(menu).toBeVisible();
  await expect(menu.getByTestId("slash-item-heading")).toContainText("标题");

  // 中文过滤词命中(spec §3.4 aliases)
  await page.keyboard.type("biao");
  await expect(menu.getByTestId("slash-item-heading")).toBeVisible();

  await page.keyboard.press("Enter");
  await expect(menu).toHaveCount(0);
  await expect(editor(page).locator("h2")).toHaveCount(1);
  await page.keyboard.type("Slash 标题");

  // 保存 → 只读区出现标题,无字面 `/biao`
  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  await expect(
    preview.getByRole("heading", { name: "Slash 标题" }),
  ).toBeVisible();
  await expect(preview).not.toContainText("/biao");
});

test("无命中显示「无匹配命令」;Esc 关闭,`/` 留作纯文本", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "645 Slash 无命中", {
    description: "",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();

  await page.keyboard.type("/xyz");
  await expect(page.getByTestId("slash-menu")).toContainText("无匹配命令");

  await page.keyboard.press("Escape");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page)).toContainText("/xyz");
});
