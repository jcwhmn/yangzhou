// spec 0280(YPJ-425):右栏依赖摘要行「依赖 N(⛔M)」点击跳「依赖+清单」tab
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

test("右栏依赖摘要行:计数文案 + 点击跳依赖 tab", async ({
  page,
  projectKey,
}) => {
  const target = await apiCreateItem(projectKey, "425 被依赖票");
  const itemId = await apiCreateItem(projectKey, "425 主票");
  await apiCall("POST", `/api/items/${itemId}/dependencies`, {
    dependsOnItemId: target,
  });

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const sidebar = page.getByTestId("item-sidebar");
  const summary = sidebar.getByRole("button", { name: "依赖 1(⛔1)" });
  await expect(summary).toBeVisible();

  await summary.click();
  await expect(page.getByRole("button", { name: "加依赖" })).toBeVisible();
  await expect(page.getByText("425 被依赖票")).toBeVisible();
});
