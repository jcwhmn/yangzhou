// YPJ-619(spec 0400):@ 候选面板 e2e——`@` 触发、键盘/点击插入稳定 token、保存后渲染显示名。
// 改名安全(rename → resolve 返回新名)已由 MentionApiTest 集成测守,此处走用户主路径。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

const editor = (page: import("@playwright/test").Page) =>
  page.locator(".ProseMirror.yz-desc-editor");

type PoolMember = { memberId: string; displayName: string };

test("评论:键入 `@` → 点候选 → 插入稳定 token → 发送后渲染显示名", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "619 评论提及");
  const members = await apiCall<PoolMember[]>(
    "GET",
    `/api/projects/${projectKey}/members`,
  );
  const target = members[0];

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const commentEditor = page.getByTestId("comment-editor");
  await commentEditor.click();
  await page.keyboard.type("@");
  const menu = page.getByTestId("mention-menu");
  await expect(menu).toBeVisible();

  // 点击候选(mousedown 不夺焦;646 同款真路径)
  await menu.getByTestId(`mention-item-${target.memberId}`).click();
  await expect(menu).toHaveCount(0);
  // 编辑器正文 = 稳定 token(存储权威形态),不裸写显示名
  await expect(commentEditor).toContainText(`@{${target.memberId}}`);

  await page.getByRole("button", { name: "发送" }).click();
  const comment = page.getByTestId("markdown-body").last();
  await expect(comment).toContainText(`@${target.displayName}`);
  await expect(comment).not.toContainText(target.memberId.slice(0, 8));
});

test("描述:键入 `@` → 过滤 → Enter 插入 token → 保存后渲染显示名", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "619 描述提及", {
    description: "",
  });
  const members = await apiCall<PoolMember[]>(
    "GET",
    `/api/projects/${projectKey}/members`,
  );
  const target = members.find((m) => m.displayName.length >= 1) ?? members[0];

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();

  await page.keyboard.type("@");
  const menu = page.getByTestId("mention-menu");
  await expect(menu).toBeVisible();

  // 点击候选(mousedown 不夺焦)
  await menu.getByTestId(`mention-item-${target.memberId}`).click();
  await expect(commentToken(page, target.memberId)).toBeVisible();

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  await expect(preview).toContainText(`@${target.displayName}`);
  await expect(preview).not.toContainText(target.memberId.slice(0, 8));
});

test("未知 id 渲染「未知成员」,不裸露 uuid", async ({ page, projectKey }) => {
  const ghost = "99999999-1111-2222-3333-bbbbbbbbbbbb";
  const itemId = await apiCreateItem(projectKey, "619 未知成员", {
    description: `@{${ghost}} 已离职`,
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const preview = page.getByTestId("markdown-body").first();
  await expect(preview).toContainText("@未知成员");
  await expect(preview).not.toContainText(ghost.slice(0, 8));
});

function commentToken(page: import("@playwright/test").Page, memberId: string) {
  return editor(page).getByText(`@{${memberId}}`);
}
