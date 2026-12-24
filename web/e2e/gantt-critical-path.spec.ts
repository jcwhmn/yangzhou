// YPJ-211(spec 0415 S3):甘特关键路径——菱形 A(8h)→B(16h)→C(4h) 且 A→D(24h):
// dist A=8,B=24,C=28,D=32 → 关键路径 [A, D]。A/D 行出「关键」标记,B/C 不出。
// 后端契约(criticalPathItemIds)由 GanttApiTest 锁;此处只走用户主路径。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

test("关键路径:A/D 行标红,B/C 不标;后端算好前端只渲染", async ({
  page,
  projectKey,
}) => {
  const est = (id: string, hours: number) =>
    apiCall("PATCH", `/api/items/${id}`, {
      estimateValue: hours,
      estimateUnit: "hour",
    });
  const a = await apiCreateItem(projectKey, "E2E 关键A", { estimate: false });
  const b = await apiCreateItem(projectKey, "E2E 支线B", { estimate: false });
  const c = await apiCreateItem(projectKey, "E2E 支线C", { estimate: false });
  const d = await apiCreateItem(projectKey, "E2E 关键D", { estimate: false });
  await est(a, 8);
  await est(b, 16);
  await est(c, 4);
  await est(d, 24);
  await apiCall("POST", `/api/items/${b}/dependencies`, { dependsOnItemId: a });
  await apiCall("POST", `/api/items/${c}/dependencies`, { dependsOnItemId: b });
  await apiCall("POST", `/api/items/${d}/dependencies`, { dependsOnItemId: a });

  // 行号从甘特 API 回读(前端 testid 用 number,不用猜)
  const gantt = await apiCall<{
    rows: { title: string; number: string }[];
    criticalPathItemIds: string[];
  }>("GET", `/api/projects/${projectKey}/gantt?scope=all`);
  const numByTitle: Record<string, string> = {};
  for (const r of gantt.rows) numByTitle[r.title] = r.number;
  expect(gantt.criticalPathItemIds).toHaveLength(2);

  await page.goto(`/p/${projectKey}/gantt`);
  await page.getByRole("combobox").first().click();
  await page.getByRole("option", { name: "全部" }).click();

  await expect(page.getByText("E2E 关键A")).toBeVisible();
  await expect(
    page.getByTestId(`gantt-critical-${numByTitle["E2E 关键A"]}`),
  ).toHaveText("关键");
  await expect(
    page.getByTestId(`gantt-critical-${numByTitle["E2E 关键D"]}`),
  ).toHaveText("关键");
  await expect(
    page.getByTestId(`gantt-critical-${numByTitle["E2E 支线B"]}`),
  ).toHaveCount(0);
  await expect(
    page.getByTestId(`gantt-critical-${numByTitle["E2E 支线C"]}`),
  ).toHaveCount(0);
});
