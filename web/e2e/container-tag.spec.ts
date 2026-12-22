// YPJ-649(spec 0396):伞票标记 —— 有子票的父票卡片出现「伞票」,无子票的票不出现。
// 展开看板(无 active sprint 时根页显示 backlog 补集),断言走 testid 不依赖文案。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

test("649 伞票标记:父票有子票才标", async ({ page, projectKey }) => {
  const parent = await apiCreateItem(projectKey, "649 父票(有子票)");
  await apiCall("POST", `/api/projects/${projectKey}/items`, {
    title: "649 子票",
    parentItemId: parent,
  });
  const plain = await apiCreateItem(projectKey, "649 普通票(无子票)");

  await page.goto(`/p/${projectKey}`);
  // 父票卡片带标记;普通票卡片不带(总数 1 → 关掉父票带来的歧义)
  const tags = page.getByTestId("card-container-tag");
  await expect(tags).toHaveCount(1);
  await expect(
    page.locator(`[data-testid="card-container-tag"]`).first(),
  ).toContainText("伞票");

  // 普通票所在卡片无该标记:用标题锚定其卡片容器
  const plainCard = page
    .getByText("649 普通票(无子票)")
    .locator("xpath=ancestor::div[contains(@class,'MuiCard-root')]");
  await expect(plainCard.getByTestId("card-container-tag")).toHaveCount(0);
  await expect(plain).toBeTruthy();
});
