// 0399(YPJ-618):评论编辑主路径——发评论 → 编辑 → 保存 → 展示更新 + 「已编辑」标记。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

test("评论:发→编辑→保存→展示新正文且带「已编辑」", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "618 评论编辑");
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  // 发一条
  const editor = page.getByTestId("comment-editor");
  await expect(editor).toBeVisible();
  await editor.click();
  await page.keyboard.type("初版评论");
  await page.getByRole("button", { name: "发送" }).click();
  await expect(page.getByText("初版评论")).toBeVisible();

  // 编辑该项(描述区也有「编辑」按钮,故按评论编辑按钮的 testid 前缀定位)
  await page.locator('[data-testid^="comment-edit-"]').first().click();
  // MUI multiline 渲染两个 textarea(其一带 aria-hidden),用 aria-label 定位可编辑那个
  const input = page.getByRole("textbox", { name: "编辑评论" });
  await expect(input).toHaveValue("初版评论");
  await input.click();
  await page.keyboard.press("ControlOrMeta+a");
  await page.keyboard.type("改后评论");
  await page.getByTestId("comment-edit-save").click();

  // 展示更新 + 已编辑标记 + 编辑态退出
  await expect(page.getByText("改后评论")).toBeVisible();
  await expect(page.getByText("初版评论")).toHaveCount(0);
  await expect(page.getByTestId("comment-edited")).toHaveCount(1);
  await expect(page.getByTestId("comment-edit-input")).toHaveCount(0);

  // 服务端也真的改了(防「UI 只是本地回填」)
  const list = await apiCall<{ body: string; edited?: boolean }[]>(
    "GET",
    `/api/items/${itemId}/comments`,
  );
  expect(list[0].body).toBe("改后评论");
  expect(list[0].edited).toBe(true);
});
