// YPJ-648(spec 0394):模板管理 UI + 编辑器集成 —— 配置模板 → 编辑器 / 选中 → 插入结构正确。
// 单测覆盖命令映射/插入解析/undo/面板拉取接线(lib + description);此处走用户主路径。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem, uniqueKey } from "./support/helpers";

// 评论编辑器(YPJ-616)也挂 ProseMirror,须圈定描述编辑器自身 class(A157 同类失配)
const editor = (page: import("@playwright/test").Page) =>
  page.locator(".ProseMirror.yz-desc-editor");

test("管理页配置模板 → 编辑器 / 选中 → 插入结构正确", async ({
  page,
  projectKey,
}) => {
  const alias = `e2e-${uniqueKey().slice(1).toLowerCase()}`; // 每轮唯一,形状过 ^[a-z0-9][a-z0-9-]*$

  // 1. 管理页建模板(种子账号 = workspace admin)
  await page.goto("/templates");
  await page.getByRole("button", { name: "新建模板" }).click();
  await page.getByLabel("关键字").fill(alias);
  await page.getByLabel("名称").fill("站会");
  await page.getByLabel("内容(Markdown)").fill("## 站会\n- 昨天\n- 今天");
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "已保存" })
    .click();
  await expect(page.getByRole("cell", { name: alias })).toBeVisible();

  // 2. 描述编辑器:/ 面板过滤出模板命令并插入
  const itemId = await apiCreateItem(projectKey, "648 模板插入", {
    description: "旧正文",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();
  // 触发判定要求光标前为空或空白结尾(spec 0391 §3.1);点击落在「旧正文」中间 → 先开一个空段落
  await editor(page).press("Enter");
  await editor(page).pressSequentially(`/${alias}`);
  const item = page.getByTestId(`slash-item-tpl-${alias}`);
  await expect(item).toBeVisible();
  await item.click();
  await expect(
    editor(page).getByRole("heading", { name: "站会" }),
  ).toBeVisible();
  await expect(editor(page).getByRole("listitem").first()).toContainText(
    "昨天",
  );

  // 3. 保存后只读区渲染同一结构;模板删除不影响已插入内容
  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  await expect(preview.getByRole("heading", { name: "站会" })).toBeVisible();
  await expect(preview).toContainText("旧正文");

  const tpl = await apiCall<{ alias: string; templateId: string }[]>(
    "GET",
    "/api/content-templates",
  );
  const target = tpl.find((x) => x.alias === alias)!;
  await apiCall("DELETE", `/api/content-templates/${target.templateId}`);
  await page.reload();
  await expect(
    page.getByTestId("markdown-body").first().getByRole("heading", {
      name: "站会",
    }),
  ).toBeVisible();
});
