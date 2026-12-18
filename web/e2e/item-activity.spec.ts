// YPJ-488(spec 0341):详情页头刷新按钮——点后活动日志就地更新,不必 F5
import { expect, test } from "@playwright/test";
import {
  apiCall,
  apiCreateItem,
  apiCreateProject,
  apiToken,
  patchContext,
  uniqueKey,
} from "./support/helpers";

test.beforeEach(({ page }) => patchContext(page.context()));

test("488 页头刷新按钮拉入新活动", async ({ page }) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const itemId = await apiCreateItem(key, "刷新前标题");
  const token = await apiToken();
  await page.goto("/login");
  await page.evaluate((t) => localStorage.setItem("yz-token", t), token);
  await page.goto(`/p/${key}/i/${itemId}`);
  await page.getByRole("tab", { name: "日志" }).click();
  await expect(page.getByText("活动日志")).toBeVisible();

  // 旁路改标题(模拟别的用户/CLI 动作):页面不自动更新
  await apiCall("PATCH", `/api/items/${itemId}`, { title: "刷新后标题" });
  await expect(page.getByText(/标题变更: 刷新前标题 → 刷新后标题/)).toHaveCount(
    0,
  );

  await page.getByLabel("刷新", { exact: true }).click();
  await expect(
    page.getByText(/标题变更: 刷新前标题 → 刷新后标题/),
  ).toBeVisible();
});
