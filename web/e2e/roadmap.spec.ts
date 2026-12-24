// YPJ-214(spec 0417):工作区级多项目 roadmap——每项目一条泳道包络条 + 范围过滤 + 入口。
import { expect, test } from "./support/fixtures";
import {
  apiAssignMe,
  apiCall,
  apiCreateItem,
  apiCreateProject,
  injectToken,
  uniqueKey,
} from "./support/helpers";

const d = (offset: number) => {
  const t = new Date();
  t.setDate(t.getDate() + offset);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${t.getFullYear()}-${p(t.getMonth() + 1)}-${p(t.getDate())}`;
};

async function datedItem(key: string, title: string) {
  const id = await apiCreateItem(key, title);
  await apiCall("PATCH", `/api/items/${id}`, {
    startDate: d(-2),
    dueDate: d(2),
  });
  return id;
}

async function pickScope(page: import("@playwright/test").Page, label: string) {
  await expect(async () => {
    if (
      await page
        .getByRole("listbox")
        .isVisible()
        .catch(() => false)
    )
      await page.keyboard.press("Escape");
    await page.getByTestId("roadmap-scope").click();
    await page.getByRole("option", { name: label }).click();
    await expect(page.getByRole("listbox")).toBeHidden();
  }).toPass({ timeout: 15_000 });
}

test("R1 多项目泳道显示包络条 + R2 点击泳道跳项目甘特", async ({
  page,
  projectKey,
}) => {
  await datedItem(projectKey, "E2E roadmap A1");
  const second = uniqueKey();
  await apiCreateProject(second);
  await datedItem(second, "E2E roadmap B1");

  await page.goto("/roadmap");
  await expect(page.getByTestId(`roadmap-lane-${projectKey}`)).toBeVisible({
    timeout: 15_000,
  });
  await expect(page.getByTestId(`roadmap-lane-${projectKey}`)).toContainText(
    "1 项",
  );
  await expect(page.getByTestId(`roadmap-lane-${second}`)).toBeVisible();
  await expect(page.getByTestId(`roadmap-bar-${projectKey}`)).toBeVisible();
  await expect(page.getByTestId(`roadmap-bar-${second}`)).toBeVisible();

  await page.getByTestId(`roadmap-lane-${projectKey}`).click();
  await expect(page).toHaveURL(new RegExp(`/p/${projectKey}/gantt$`));
});

test("R3 范围切未完结:仅 FINAL 项目无包络条,切回全部恢复", async ({ page }) => {
  await injectToken(page);
  const key = uniqueKey();
  await apiCreateProject(key);
  const id = await datedItem(key, "E2E roadmap 完成票");
  await apiAssignMe(id);
  const proj = await apiCall<{
    statuses: { statusId: string; name: string }[];
  }>("GET", `/api/projects/${key}`);
  const done = proj.statuses.find((s) => s.name === "Done")!.statusId;
  await apiCall("PATCH", `/api/items/${id}`, { statusItemId: done });

  await page.goto("/roadmap");
  await expect(page.getByTestId(`roadmap-bar-${key}`)).toBeVisible({
    timeout: 15_000,
  });

  await pickScope(page, "未完结");
  await expect(page.getByTestId(`roadmap-bar-${key}`)).toHaveCount(0);
  await expect(page.getByTestId(`roadmap-row-${key}`)).toContainText(
    "无排期条目",
  );

  await pickScope(page, "全部");
  await expect(page.getByTestId(`roadmap-bar-${key}`)).toBeVisible();
});

test("R4 首页与顶栏入口可达路线图", async ({ page }) => {
  await injectToken(page);
  await page.goto("/");
  const entry = page.getByRole("link", { name: "路线图" }).first();
  await expect(entry).toBeVisible({ timeout: 15_000 });
  await entry.click();
  await expect(page).toHaveURL(/\/roadmap$/);
  await expect(page.getByTestId("roadmap-scope")).toBeVisible();
});
