// YPJ-319(spec 0196):工作区页顶栏「‹ 上次项目」回看板 + 项目内面包屑
import { expect, test } from "./support/fixtures";

test("顶栏回上次项目 + 项目页面包屑 @smoke", async ({ page, projectKey }) => {
  await page.goto(`/p/${projectKey}/board`);
  const crumb = page.getByLabel("breadcrumb");
  await expect(crumb).toContainText("主页");
  await expect(crumb).toContainText("看板");

  // 顶栏「成员」(admin 可见)→ 工作区页:面包屑消失、「‹ KEY」出现
  await page.getByRole("link", { name: "成员", exact: true }).click();
  await expect(page).toHaveURL(/\/members$/);
  await expect(page.getByLabel("breadcrumb")).toHaveCount(0);
  const back = page.getByRole("link", { name: `‹ ${projectKey}` });
  await expect(back).toBeVisible();

  // 点回 → 看板,面包屑回来
  await back.click();
  await expect(page).toHaveURL(new RegExp(`/p/${projectKey}/board$`));
  await expect(crumb).toContainText("看板");

  // 其它项目页:末节点随路由段
  await page.goto(`/p/${projectKey}/table`);
  await expect(crumb).toContainText("表格");
});
