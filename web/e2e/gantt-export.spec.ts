// YPJ-215(spec 0420):甘特导出 PNG 下载 + 打印窗口;截图图片内容正确性归手工测试。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

test("甘特导出:导出 PNG 触发下载;打印弹窗被拦截时 toast 不崩页", async ({
  page,
  projectKey,
}) => {
  const a = await apiCreateItem(projectKey, "E2E 导出 A", { estimate: true });
  await apiCall("PATCH", `/api/items/${a}`, {
    startDate: "2026-12-01",
    dueDate: "2026-12-05",
  });
  // 确定性 stub:window.open 恒 null → 走「弹窗被拦截」分支(真弹打印窗归手工测试)
  await page.addInitScript(() => {
    window.open = () => null;
  });
  await page.goto(`/p/${projectKey}/gantt`);
  // 默认 scope=看板;同 gantt-baseline 先切「全部」再断言行可见
  await page.getByTestId("gantt-scope").click();
  await page.getByRole("option", { name: "全部" }).click();
  await expect(page.getByText("E2E 导出 A")).toBeVisible();

  const downloadPromise = page.waitForEvent("download");
  await page.getByTestId("gantt-export-png").click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toBe(`${projectKey}-gantt.png`);

  await page.getByTestId("gantt-print").click();
  await expect(page.getByText("打印窗口被拦截,请允许弹窗后重试")).toBeVisible();
});
