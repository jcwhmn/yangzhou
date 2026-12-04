// YPJ-264(spec 0198):悬浮票占位——详情右栏空值灰字提示(缺省预估链值 / 缺省开始锚=当前时间),不写值
import { expect, test } from "./support/fixtures";
import { apiCreateItem, fillDate } from "./support/helpers";

test("悬浮票占位:空预估显「缺省:5天」、空开始显「缺省:当前时间」;填值保存后消失 @smoke", async ({
  page,
  projectKey,
}) => {
  // 三无票(无预估/无日期;fresh 项目 m 档=5day、偏移 0 → 两条占位全显)
  const itemId = await apiCreateItem(projectKey, "悬浮占位票");

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await expect(page.getByText("缺省:5天")).toBeVisible();
  await expect(page.getByText("缺省:当前时间", { exact: true })).toBeVisible();

  // 填预估(自定义 2h)+ 开始日期 → 保存 → 两处占位消失
  await page.getByLabel("预估").click();
  await page.getByRole("option", { name: /自定义/ }).click();
  await page.getByLabel("数值", { exact: true }).fill("2");
  // 取「今天+3」而非固定日期:DateInput 聚焦空值会预填今天,
  // 若填今天则各段值不变、fill 不触发变更、dirty 不置位,失焦会把草稿清空。
  // 固定日期迟早撞上当天,故用相对日期。
  const start = new Date();
  start.setDate(start.getDate() + 3);
  const iso = `${start.getFullYear()}-${String(start.getMonth() + 1).padStart(2, "0")}-${String(start.getDate()).padStart(2, "0")}`;
  await fillDate(page, "开始日期", iso);
  await page.getByRole("button", { name: "保存" }).click();
  await expect(page.getByText("缺省:5天")).toHaveCount(0);
  await expect(page.getByText("缺省:当前时间")).toHaveCount(0);
});
