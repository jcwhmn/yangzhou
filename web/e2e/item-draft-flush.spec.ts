// spec 0279(YPJ-424):Save 按钮移回主列 + flush-then-reload(动作入口前先交草稿,修 YPJ-161 草稿被吞)
import { expect, test } from "./support/fixtures";
import { apiAssignMe, apiCreateItem, selectOption } from "./support/helpers";

/** 焦点离开输入框:useItemNav 的 keydown 在 INPUT/TEXTAREA 聚焦时让位(spec 0168) */
const blur = (page: import("@playwright/test").Page) =>
  page.evaluate(() => (document.activeElement as HTMLElement | null)?.blur());

/** YPJ-615(spec 0385)后描述改为「只读渲染 + 编辑态 Tiptap」:接线走「编辑」按钮 + contenteditable
 *  (原来直接 getByLabel("描述").fill 的写法已随 615 失配;本文件只在 QA e2e:all 跑,CI 仅 @smoke 故未早暴露) */
// 评论编辑器(YPJ-616)也挂 ProseMirror,须圈定描述编辑器自身 class(A157 同类失配)
const editorBox = (page: import("@playwright/test").Page) =>
  page.locator(".ProseMirror.yz-desc-editor");

const fillDesc = async (
  page: import("@playwright/test").Page,
  text: string,
) => {
  await page.getByTestId("desc-edit").click();
  const box = editorBox(page);
  await expect(box).toBeVisible();
  await box.click();
  await page.keyboard.press("ControlOrMeta+a");
  await page.keyboard.type(text);
};

test("按钮位置:主列「保存」不在右栏,点击后持久", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "424 按钮位置");
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  // 右栏清一色即时保存——保存行已迁主列
  const sidebar = page.getByTestId("item-sidebar");
  await expect(sidebar).toBeVisible();
  await expect(sidebar.getByRole("button", { name: "保存" })).toHaveCount(0);

  await page.getByLabel("标题").fill("424 按钮位置改");
  await page.getByRole("button", { name: "保存", exact: true }).click();
  await expect(page.getByText("已保存")).toBeVisible();

  await page.reload();
  await expect(page.getByLabel("标题")).toHaveValue("424 按钮位置改");
});

test("迁状态前 flush 草稿:标题/描述不被回填吞掉", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "424 草稿件");
  await apiAssignMe(itemId); // 开工须有主(否则 409 → 补指派弹窗)
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  await page.getByLabel("标题").fill("424 草稿标题");
  await fillDesc(page, "424 草稿描述");
  await selectOption(page, "item 状态", "In Progress");
  await expect(page.getByRole("combobox", { name: "item 状态" })).toHaveValue(
    "In Progress",
  );

  await page.reload();
  await expect(page.getByLabel("标题")).toHaveValue("424 草稿标题");
  await expect(page.getByTestId("markdown-body").first()).toContainText(
    "424 草稿描述",
  );
});

test("Ctrl+→ 切票前 flush 草稿", async ({ page, projectKey }) => {
  const first = await apiCreateItem(projectKey, "424 切票一");
  await apiCreateItem(projectKey, "424 切票二");
  await page.goto(`/p/${projectKey}/i/${first}`);
  await expect(page.getByText(/1 \/ 2/)).toBeVisible({ timeout: 10000 });

  await fillDesc(page, "424 切票草稿");
  await blur(page);
  await page.keyboard.press("Control+ArrowRight");
  await expect(page.getByText(/2 \/ 2/)).toBeVisible({ timeout: 10000 });

  await page.goto(`/p/${projectKey}/i/${first}`);
  await expect(page.getByTestId("markdown-body").first()).toContainText(
    "424 切票草稿",
  );
});
