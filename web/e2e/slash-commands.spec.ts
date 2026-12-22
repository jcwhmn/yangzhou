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

  // 中文过滤词命中(spec §3.4 aliases);「biao」自 646 起同时命中 标题1/标题2,改用唯一别名 h2
  await page.keyboard.type("h2");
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
  await expect(preview).not.toContainText("/h2");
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

// ---- YPJ-646(spec 0393):P0 命令集。每条命令 1 条 + 中文过滤 + 与 Markdown 快捷输入共存。 ----

async function gotoEditor(
  page: import("@playwright/test").Page,
  projectKey: string,
  title: string,
) {
  const itemId = await apiCreateItem(projectKey, title, { description: "" });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();
}

test("「/h1」→ Enter → h1 落文档", async ({ page, projectKey }) => {
  await gotoEditor(page, projectKey, "646 slash h1");
  await page.keyboard.type("/h1");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator("h1")).toHaveCount(1);
});

test("「/h3」→ Enter → h3 落文档", async ({ page, projectKey }) => {
  await gotoEditor(page, projectKey, "646 slash h3");
  await page.keyboard.type("/h3");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator("h3")).toHaveCount(1);
});

test("「/ul」→ Enter → 无序列表落文档", async ({ page, projectKey }) => {
  await gotoEditor(page, projectKey, "646 slash ul");
  await page.keyboard.type("/ul");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator("ul")).toHaveCount(1);
  await page.keyboard.type("甲项");
  await expect(editor(page).locator("li")).toContainText("甲项");
});

test("「/ol」→ Enter → 有序列表落文档", async ({ page, projectKey }) => {
  await gotoEditor(page, projectKey, "646 slash ol");
  await page.keyboard.type("/ol");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator("ol")).toHaveCount(1);
});

test("「/todo」→ Enter → 任务列表落文档", async ({ page, projectKey }) => {
  await gotoEditor(page, projectKey, "646 slash todo");
  await page.keyboard.type("/todo");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator('ul[data-type="taskList"]')).toHaveCount(1);
});

test("「/url」→ prompt 给 URL → 链接落文档,保存后预览可点", async ({
  page,
  projectKey,
}) => {
  await gotoEditor(page, projectKey, "646 slash link");
  page.on("dialog", (d) => d.accept("https://example.com/x"));
  await page.keyboard.type("/url");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  const a = editor(page).locator('a[href="https://example.com/x"]');
  await expect(a).toHaveCount(1);
  await expect(a).toHaveText("https://example.com/x");

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  await expect(
    page
      .getByTestId("markdown-body")
      .first()
      .locator('a[href="https://example.com/x"]'),
  ).toHaveCount(1);
});

test("中文过滤:「/标题」面板出三条标题,点选标题3 → h3", async ({
  page,
  projectKey,
}) => {
  await gotoEditor(page, projectKey, "646 slash 中文过滤");
  await page.keyboard.type("/标题");
  const menu = page.getByTestId("slash-menu");
  await expect(menu.getByTestId("slash-item-heading1")).toBeVisible();
  await expect(menu.getByTestId("slash-item-heading")).toBeVisible();
  await expect(menu.getByTestId("slash-item-heading3")).toBeVisible();
  await menu.getByTestId("slash-item-heading3").click();
  await expect(menu).toHaveCount(0);
  await expect(editor(page).locator("h3")).toHaveCount(1);
});

test("与 Markdown 快捷输入共存:「# 」出 h1,再「/任务」出任务列表", async ({
  page,
  projectKey,
}) => {
  await gotoEditor(page, projectKey, "646 slash 与 markdown 共存");
  await page.keyboard.type("# ");
  await expect(editor(page).locator("h1")).toHaveCount(1);
  // h1 内 Enter 换新块再 slash:toggle 列表会替换所在块,不换行则 h1 消失(tiptap 语义)
  await page.keyboard.press("Enter");
  await page.keyboard.type("/任务");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator('ul[data-type="taskList"]')).toHaveCount(1);
  await expect(editor(page).locator("h1")).toHaveCount(1);
});

// ---- YPJ-624(spec 0398):P1 结构化/行内命令 + 表格行列参数 ----

test("「/表格」→ 参数 2x2 → 表头行 + 2 行 2 列落文档", async ({
  page,
  projectKey,
}) => {
  await gotoEditor(page, projectKey, "624 slash table");
  page.on("dialog", (d) => d.accept("2x2"));
  await page.keyboard.type("/表格");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  const table = editor(page).locator("table");
  await expect(table).toHaveCount(1);
  await expect(table.locator("tr")).toHaveCount(2);
  await expect(table.locator("th")).toHaveCount(2);
});

test("「/粗体」无选区 → 插占位并选中,直接键入即替换", async ({
  page,
  projectKey,
}) => {
  await gotoEditor(page, projectKey, "624 slash bold");
  await page.keyboard.type("/粗体");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator("strong")).toHaveCount(1);
  // 占位已被选中:键入即替换,不留占位字
  await page.keyboard.type("要点");
  await expect(editor(page).locator("strong")).toHaveText("要点");
  await expect(editor(page)).not.toContainText("粗体");
});

test("「/codeblock」→ 代码块落文档", async ({ page, projectKey }) => {
  await gotoEditor(page, projectKey, "624 slash codeblock");
  await page.keyboard.type("/codeblock");
  await page.keyboard.press("Enter");
  await expect(page.getByTestId("slash-menu")).toHaveCount(0);
  await expect(editor(page).locator("pre")).toHaveCount(1);
  await page.keyboard.type("const a = 1;");
  await expect(editor(page).locator("pre")).toContainText("const a = 1;");
});
