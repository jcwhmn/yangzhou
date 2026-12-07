// 工时手动修正主路径(spec 0255 §三,YPJ-272):API 补录 → 工时 tab 手动行 → 修正分钟 → 弹窗删除。
// 自动段/争议徽标无 GitHub fixture,e2e 不造,由组件测试覆盖(As-built)。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

test("工时——补录/修正/删除主路径 @smoke", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "工时修正票");
  await apiCall("POST", `/api/items/${itemId}/time-entries`, {
    minutes: 60,
    note: null,
  });

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByRole("tab", { name: "工时" }).click();

  // 手动行 + 合计 1h(条目页描述区也有删除按钮,行操作一律收敛到工时行容器内)
  const timeRow = page
    .locator("div")
    .filter({ hasText: "手动" })
    .filter({ hasText: "me · " })
    .last();
  await expect(timeRow.getByText("手动", { exact: true })).toBeVisible();
  await expect(page.getByText("1h 0m", { exact: true }).first()).toBeVisible();

  // 修正 60 → 30(行内编辑;两个"分钟"输入中行内编辑在前)
  timeRow.getByRole("button", { name: "修正" }).click();
  // 编辑态容器 = 含「取消」按钮的最内层 div(sidebar 里程碑表单也有保存,须收敛)
  const edit = page
    .locator("div")
    .filter({ has: page.getByRole("button", { name: "取消" }) })
    .last();
  await edit.getByRole("spinbutton").fill("30");
  await edit.getByRole("button", { name: "保存" }).click();
  await expect(page.getByText("30m", { exact: true }).first()).toBeVisible();

  // 删除:弹窗取消 → 行仍在;再删确认 → 行消失
  await timeRow.getByRole("button", { name: "删除" }).click();
  await expect(page.getByText("删除工时记录?")).toBeVisible();
  await page.getByRole("dialog").getByRole("button", { name: "取消" }).click();
  await expect(page.getByText("删除工时记录?")).toHaveCount(0);
  await timeRow.getByRole("button", { name: "删除" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "删除" }).click();
  await expect(page.getByText("30m", { exact: true }).first()).toHaveCount(0);
  await expect(page.getByText("删除后不可恢复")).toHaveCount(0);
});
