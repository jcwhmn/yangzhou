// YPJ-282(spec 0268):右栏即时保存——计划起止/优先级变更即 PATCH(防抖),刷新后值持久,无保存按钮依赖。
import { expect, test } from "./support/fixtures";
import { apiCall, fillDate } from "./support/helpers";

test("改截止日期与优先级 → 防抖自动 PATCH → 刷新持久,无需点保存", async ({
  page,
  projectKey,
}) => {
  const item = await apiCall<{ itemId: string }>(
    "POST",
    `/api/projects/${projectKey}/items`,
    { title: "E2E 即时保存件" },
  );
  await page.goto(`/p/${projectKey}/i/${item.itemId}`);

  await fillDate(page, "截止日期", "2026-12-31");
  await page.getByLabel("年", { exact: true }).nth(1).blur(); // DateInput blur 提交 onChange

  const prio = page.getByRole("combobox", { name: "优先级" });
  await prio.click();
  await page.getByRole("option", { name: "P1", exact: true }).click();

  // 防抖 800ms + PATCH + 回填;等穳定窗口过后刷新验证持久(硬信号 = 值已落库)
  await page.waitForTimeout(1_800);

  await page.reload();
  const dueGroup = page.getByRole("group", { name: "截止日期", exact: true });
  await expect(dueGroup).toHaveAttribute("data-value", /2026-12-31/);
  await expect(page.getByRole("combobox", { name: "优先级" })).toHaveValue(
    "P1",
  );
});

test("清空预估数值 → estInvalid 期间不自动提交,无 400 错误条", async ({
  page,
  projectKey,
}) => {
  const item = await apiCall<{ itemId: string }>(
    "POST",
    `/api/projects/${projectKey}/items`,
    { title: "E2E 必填预估件", estimateValue: 2, estimateUnit: "hour" },
  );
  await page.goto(`/p/${projectKey}/i/${item.itemId}`);
  await page.getByLabel("数值", { exact: true }).fill("");
  await page.waitForTimeout(1_200); // 越过防抖窗:无效值静默,不发 PATCH
  await expect(page.getByText("保存失败")).toHaveCount(0);
});
