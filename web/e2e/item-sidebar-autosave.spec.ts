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

// YPJ-507(spec 0300 As-built)走查实锤修复回归:start/due 同发被后端视为双显式排期窗口(start>due → 400 静默失败)。
// 修复后:start 改动不携带 dueDate → 0151 果随因(due = start + estimate)。
test("改开始时刻 15:00 → 不被 400 打回,截止按预估果随因铺算 18:00,刷新持久", async ({
  page,
  projectKey,
}) => {
  const item = await apiCall<{ itemId: string }>(
    "POST",
    `/api/projects/${projectKey}/items`,
    { title: "E2E 改开始时刻", estimateValue: 3, estimateUnit: "hour" },
  );
  await apiCall("PATCH", `/api/items/${item.itemId}`, {
    startDate: "2026-12-16T09:00",
    dueDate: "2026-12-16T12:00",
  });
  await page.goto(`/p/${projectKey}/i/${item.itemId}`);
  await page.getByLabel("开始时刻").fill("15:00");
  await page.waitForTimeout(1_800); // 防抖 + PATCH + 回填
  await expect(page.getByLabel("开始时刻")).toHaveValue("15:00");
  await expect(page.getByLabel("截止时刻")).toHaveValue("18:00");
  await page.reload();
  await expect(page.getByLabel("开始时刻")).toHaveValue("15:00");
  await expect(page.getByLabel("截止时刻")).toHaveValue("18:00");
});

// YPJ-507 走查实锤回归:当前值恰为档位时选「自定义」,修复前数值框永不出现。
test("预估:档位值下选「自定义」→ 数值框出现,改 2 天持久", async ({
  page,
  projectKey,
}) => {
  await apiCall("PATCH", `/api/projects/${projectKey}/settings`, {
    estimateScales: [{ key: "m", label: "中", value: 5, unit: "day" }],
  });
  const item = await apiCall<{ itemId: string }>(
    "POST",
    `/api/projects/${projectKey}/items`,
    { title: "E2E 自定义预估", estimateValue: 5, estimateUnit: "day" },
  );
  await page.goto(`/p/${projectKey}/i/${item.itemId}`);
  await page.getByRole("combobox", { name: "预估" }).click();
  await page.getByRole("option", { name: "自定义" }).click();
  const num = page.getByLabel("数值", { exact: true });
  await expect(num).toHaveValue("5");
  await num.fill("2");
  await page.waitForTimeout(1_800);
  await page.reload();
  await expect(page.getByLabel("数值", { exact: true })).toHaveValue("2");
  // MUI TextField select 的 combobox role 在 div 上,toHaveValue 不适用 → 断言用户可见文本(隐藏 input 实值 = day,见问题台账 2026-12-16)
  await expect(page.getByRole("combobox", { name: "单位" })).toHaveText("天");
});
