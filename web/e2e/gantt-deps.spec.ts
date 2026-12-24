// YPJ-260(spec 0408 S4):甘特 FS 依赖箭头——A→B 可见;端点被过滤后消失。
// 后端契约(dependencies 字段)由 GanttApiTest 锁;几何由 depsGeometry.test 锁;此处只走用户主路径。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

const day = (offset: number) => {
  const d = new Date(2026, 0, 1);
  d.setDate(d.getDate() + offset);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

test("依赖箭头:前置→后继连线可见;端点离开范围后箭头消失", async ({
  page,
  projectKey,
}) => {
  const before = await apiCreateItem(projectKey, "E2E 依赖前置", {
    estimate: false,
  });
  const after = await apiCreateItem(projectKey, "E2E 依赖后继", {
    estimate: false,
  });
  for (const [id, s, d] of [
    [before, day(-10), day(-5)],
    [after, day(-4), day(-1)],
  ] as const) {
    await apiCall("PATCH", `/api/items/${id}`, { startDate: s, dueDate: d });
  }
  // after dependsOn before → FS 边 from=before, to=after
  await apiCall("POST", `/api/items/${after}/dependencies`, {
    dependsOnItemId: before,
  });

  await page.goto(`/p/${projectKey}/gantt`);
  await page.getByRole("combobox").first().click();
  await page.getByRole("option", { name: "全部" }).click();

  await expect(page.getByText("E2E 依赖前置")).toBeVisible();
  const arrows = page.getByTestId("gantt-dep-arrows");
  await expect(arrows).toBeVisible();
  await expect(
    arrows.locator(`[data-testid="gantt-dep-arrow-${before}->${after}"]`),
  ).toHaveCount(1);

  // 把后继移入软删(回收站)→ 行不在返回集 → 端点缺失 → 该箭头不画
  await apiCall("DELETE", `/api/items/${after}`);
  await page.reload();
  await page.getByRole("combobox").first().click();
  await page.getByRole("option", { name: "全部" }).click();
  await expect(page.getByText("E2E 依赖前置")).toBeVisible();
  await expect(
    page.getByTestId(`gantt-dep-arrow-${before}->${after}`),
  ).toHaveCount(0);
});
