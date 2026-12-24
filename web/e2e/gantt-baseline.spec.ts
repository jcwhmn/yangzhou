// YPJ-210(spec 0412):甘特基线——sprint 开始时定格,甘特叠灰虚线框,开关可隐藏,改期后基线不动。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem, apiCreateSprint } from "./support/helpers";

type Row = {
  itemId: string;
  number: string;
  baselineStartDate: string | null;
  baselineDueDate: string | null;
};

async function ganttRows(key: string): Promise<Row[]> {
  const body = await apiCall<{ rows: Row[] }>(
    "GET",
    `/api/projects/${key}/gantt?scope=all`,
  );
  return body.rows;
}

test("甘特基线:开始 sprint 定格,叠灰框,开关隐藏,改期后基线不动", async ({
  page,
  projectKey,
}) => {
  const a = await apiCreateItem(projectKey, "E2E 基线 A", { estimate: true });
  const b = await apiCreateItem(projectKey, "E2E 基线 B", { estimate: true });
  for (const id of [a, b]) {
    await apiCall("PATCH", `/api/items/${id}`, {
      startDate: "2026-12-01",
      dueDate: "2026-12-05",
    });
  }
  const sprint = await apiCreateSprint(projectKey, "基线sprint");
  for (const id of [a, b]) {
    await apiCall("PUT", `/api/items/${id}/group-membership`, {
      groupId: sprint,
    });
  }
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprint}/actions/start`,
    {},
  );

  const rows = await ganttRows(projectKey);
  const rowA = rows.find((r) => r.itemId === a)!;
  expect(rowA.baselineStartDate).toBeTruthy();
  expect(rowA.baselineDueDate).toBeTruthy();

  await page.goto(`/p/${projectKey}/gantt`);
  await page.getByRole("combobox").first().click();
  await page.getByRole("option", { name: "全部" }).click();
  await expect(page.getByText("E2E 基线 A")).toBeVisible();

  const baselineA = page.getByTestId(`gantt-baseline-${rowA.number}`);
  await expect(baselineA).toBeVisible();
  const before = await baselineA.boundingBox();

  // 开关隐藏/恢复
  await page.getByTestId("gantt-baseline-toggle").click();
  await expect(baselineA).toHaveCount(0);
  await page.getByTestId("gantt-baseline-toggle").click();
  await expect(baselineA).toBeVisible();

  // 改期后计划条变长/移动,基线灰框宽度保持
  await apiCall("PATCH", `/api/items/${a}`, {
    startDate: "2026-12-01",
    dueDate: "2026-12-10",
  });
  await page.reload();
  await page.getByRole("combobox").first().click();
  await page.getByRole("option", { name: "全部" }).click();
  await expect(baselineA).toBeVisible();
  const after = await baselineA.boundingBox();
  expect(after!.width).toBeCloseTo(before!.width, 0);

  // 中途拉入新 item 不补快照 → 无基线框
  const late = await apiCreateItem(projectKey, "E2E 中途拉入", {
    estimate: true,
  });
  await apiCall("PATCH", `/api/items/${late}`, {
    startDate: "2026-12-02",
    dueDate: "2026-12-04",
  });
  await apiCall("PUT", `/api/items/${late}/group-membership`, {
    groupId: sprint,
  });
  const lateRow = (await ganttRows(projectKey)).find((r) => r.itemId === late)!;
  expect(lateRow.baselineStartDate).toBeNull();
  await page.reload();
  await page.getByRole("combobox").first().click();
  await page.getByRole("option", { name: "全部" }).click();
  await expect(
    page.getByTestId(`gantt-baseline-${lateRow.number}`),
  ).toHaveCount(0);
});
