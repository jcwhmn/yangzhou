// YPJ-472(spec 0290 §4.3):依赖阻塞门禁 e2e——拉入 409 → 完成前置 → 解锁拉入 → 卡片「等」消失。
// 主路径:UI 拉入对话框见 409 错误浮出;卡片标记在 board 页可见。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem, apiCreateSprint } from "./support/helpers";

test("依赖阻塞——拉入409_等前置标记_完成解锁", async ({ page, projectKey }) => {
  // 拉入需 active sprint(有组项目二元模型,spec 0117):建并激活
  const gid = await apiCreateSprint(projectKey, "S1");
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${gid}/actions/start`,
  );
  // 数据准备:前置 A + 依赖方 B(B 依赖 A);apiCreateItem 返回 itemId 字符串
  const aId = await apiCreateItem(projectKey, "DEP 前置 A");
  const bId = await apiCreateItem(projectKey, "DEP 依赖方 B");
  await apiCall("POST", `/api/items/${bId}/dependencies`, {
    dependsOnItemId: aId,
  });

  // 看板页拉入对话框:B 在候选里
  await page.goto(`/p/${projectKey}/board`);
  await page.getByRole("button", { name: "拉入看板" }).click();
  await page
    .locator("li", { hasText: "DEP 依赖方 B" })
    .getByRole("checkbox")
    .click();
  await page.getByRole("button", { name: "完成" }).click();

  // 409 浮出:存在未完成前置
  await expect(page.getByText(/存在未完成前置.*DEP/)).toBeVisible({
    timeout: 15000,
  });
  await page.keyboard.press("Escape");

  // API 直验:blockedBy 批量可见(卡片标记的数据源)
  const items = await apiCall<
    { itemId: string; number: string; blocked: boolean; blockedBy: string[] }[]
  >("GET", `/api/projects/${projectKey}/items`);
  const dep = items.find((i) => i.itemId === bId);
  expect(dep?.blocked).toBe(true);
  expect(dep?.blockedBy).toHaveLength(1);

  // 完成前置 A(经详情页状态下拉,走真实 UI 路径;Dropdown = combobox + listbox option,board.spec 同款)
  const aNumber = items.find((i) => i.itemId === aId)!.number;
  await page.goto(`/p/${projectKey}/i/${aNumber}`);
  await page.getByRole("combobox", { name: "item 状态" }).click();
  const listbox = page.getByRole("listbox");
  await expect(listbox).toBeVisible();
  await listbox.getByRole("option", { name: "Done" }).click();
  await expect(page.getByRole("combobox", { name: "item 状态" })).toHaveValue(
    "Done",
  );

  // 解锁:B 现在可拉入(blockedBy 空)
  const after = await apiCall<
    { itemId: string; number: string; blocked: boolean; blockedBy: string[] }[]
  >("GET", `/api/projects/${projectKey}/items`);
  const depAfter = after.find((i) => i.itemId === bId);
  expect(depAfter?.blocked).toBe(false);
  expect(depAfter?.blockedBy).toHaveLength(0);

  // B 拉入成功
  await page.goto(`/p/${projectKey}/board`);
  await page.getByRole("button", { name: "拉入看板" }).click();
  await page
    .locator("li", { hasText: "DEP 依赖方 B" })
    .getByRole("checkbox")
    .click();
  await page.getByRole("button", { name: "完成" }).click();
  await expect(page.getByText("DEP 依赖方 B")).toBeVisible({
    timeout: 15000,
  });
});
