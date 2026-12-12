// item 编号直达:顶栏跳转框 + 详情页编号 URL(YPJ-63,spec 0048)
import { expect } from "./support/fixtures";
import { test } from "./support/fixtures";
import { apiCreateItem } from "./support/helpers";

// 新建项目首个 item 编号恒为 {KEY}-1(原子取号),确定性

test("顶栏编号跳转框——回车直达详情,地址栏保持编号", async ({
  page,
  projectKey,
}) => {
  await apiCreateItem(projectKey, "E2E 直达 item");
  await page.goto("/");
  const box = page.getByPlaceholder("编号跳转,如 YPJ-59");
  await box.fill(`${projectKey}-1`);
  await box.press("Enter");
  await expect(page.getByText(`${projectKey}-1`)).toBeVisible();
  await expect(page.getByLabel("标题", { exact: true })).toHaveValue(
    "E2E 直达 item",
  );
  expect(page.url()).toContain(`/p/${projectKey}/i/${projectKey}-1`);
  // 刷新不坏
  await page.reload();
  await expect(page.getByText(`${projectKey}-1`)).toBeVisible();
});

test("编号 URL 直达——直接访问 /p/{key}/i/{NUMBER}", async ({
  page,
  projectKey,
}) => {
  await apiCreateItem(projectKey, "E2E 编号 URL item");
  await page.goto(`/p/${projectKey}/i/${projectKey}-1`);
  await expect(page.getByText(`${projectKey}-1`)).toBeVisible();
  await expect(page.getByLabel("标题", { exact: true })).toHaveValue(
    "E2E 编号 URL item",
  );
});

test("负例——非法格式就地提示;未知编号未找到", async ({ page, projectKey }) => {
  await page.goto("/");
  const box = page.getByPlaceholder("编号跳转,如 YPJ-59");
  await box.fill("abc");
  await box.press("Enter");
  await expect(page.getByText("格式:项目KEY-编号")).toBeVisible();
  await page.goto(`/p/${projectKey}/i/${projectKey}-999`);
  await expect(page.getByText("未找到该编号的 item")).toBeVisible();
});

test("再聚焦只选编号段——前缀保留,直接输数字即替换(YPJ-471)", async ({
  page,
  projectKey,
}) => {
  await apiCreateItem(projectKey, "E2E 聚焦 item 1");
  await apiCreateItem(projectKey, "E2E 聚焦 item 2");
  await page.goto(`/p/${projectKey}`);
  const box = page.getByPlaceholder("编号跳转,如 YPJ-59");
  await box.click();
  await page.keyboard.type("1");
  await box.press("Enter");
  await expect(box).toHaveValue(`${projectKey}-1`);
  // 失焦后再聚焦:选区应只覆盖编号段(前缀字长之后到末尾)
  await page.getByLabel("标题", { exact: true }).click();
  await box.click();
  const sel = await box.evaluate((el: HTMLInputElement) => [
    el.selectionStart,
    el.selectionEnd,
    el.value.length,
  ]);
  expect(sel[0]).toBe(projectKey.length + 1);
  expect(sel[1]).toBe(sel[2]);
  // 直接输数字 → 前缀保留、编号被替换
  await page.keyboard.type("2");
  await expect(box).toHaveValue(`${projectKey}-2`);
  await box.press("Enter");
  await expect(page.getByLabel("标题", { exact: true })).toHaveValue(
    "E2E 聚焦 item 2",
  );
});

test("项目上下文预填 KEY-——只输编号直达;全号跨项目仍可用", async ({
  page,
  projectKey,
}) => {
  await apiCreateItem(projectKey, "E2E 预填 item");
  await page.goto(`/p/${projectKey}`); // 项目上下文(看板)
  const box = page.getByPlaceholder("编号跳转,如 YPJ-59");
  await expect(box).toHaveValue(`${projectKey}-`);
  await box.click();
  await box.press("End");
  await box.type("1");
  await box.press("Enter");
  await expect(page.getByText(`${projectKey}-1`)).toBeVisible();
  // 清空改输其它项目全号 → 校验通过、解析照走(该编号不存在 → 未找到)
  await box.fill("YPJ-999999");
  await box.press("Enter");
  await expect(page.getByText("未找到该编号的 item")).toBeVisible();
});
