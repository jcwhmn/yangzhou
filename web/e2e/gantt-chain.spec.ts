// YPJ-324(spec 0407):「按看板顺序串联」开关 —— 虚拟依赖链仅绘制、零写入
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

const d = (offset: number) => {
  const t = new Date();
  t.setDate(t.getDate() + offset);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${t.getFullYear()}-${p(t.getMonth() + 1)}-${p(t.getDate())}`;
};

async function pickAll(page: import("@playwright/test").Page) {
  await expect(async () => {
    if (
      await page
        .getByRole("listbox")
        .isVisible()
        .catch(() => false)
    )
      await page.keyboard.press("Escape");
    await page.getByTestId("gantt-scope").click();
    await page.getByRole("option", { name: "全部" }).click();
    await expect(page.getByRole("listbox")).toBeHidden();
  }).toPass({ timeout: 15_000 });
}

test("E1 串联开关:无日期票从「未排期」进主面板,落在前一票末尾(YPJ-324)", async ({
  page,
  projectKey,
}) => {
  // 第一张:有起止(计划结束 = due)
  const a = await apiCreateItem(projectKey, "E2E 链一");
  await apiCall("PATCH", `/api/items/${a}`, {
    startDate: d(-2),
    dueDate: d(0),
  });
  // 第二张:完全无日期(默认进未排期组)
  await apiCreateItem(projectKey, "E2E 链二");

  await page.goto(`/p/${projectKey}/gantt`);
  await pickAll(page);
  await expect(page.getByText("E2E 链一")).toBeVisible();

  const rowA = page
    .locator(`a[aria-label="${projectKey}-1"]`)
    .locator("xpath=..");
  const rowB = page
    .locator(`a[aria-label="${projectKey}-2"]`)
    .locator("xpath=..");

  // 未开链:第二张在未排期分组(主面板无条)
  await expect(rowB).toBeHidden();
  await expect(page.getByText("未排期(1)")).toBeVisible();

  // 开链 → 第二张进主面板且有条
  await page.getByTestId("gantt-board-chain").click();
  await expect(rowB).toBeVisible();
  const barB = page.getByTestId(`gantt-bar-${projectKey}-2`);
  await expect(barB).toBeVisible();

  // 落位 = 第一张的计划结束(条左缘 ≈ 第一张条右缘)
  const boxA = (await page
    .getByTestId(`gantt-bar-${projectKey}-1`)
    .boundingBox())!;
  const boxB = (await barB.boundingBox())!;
  expect(Math.abs(boxB.x - (boxA.x + boxA.width))).toBeLessThan(3);

  // 关掉 → 回未排期组
  await page.getByTestId("gantt-board-chain").click();
  await expect(rowB).toBeHidden();
});

test("E2 串联开关:刷新后保持(sessionStorage),全程零写入(YPJ-324)", async ({
  page,
  projectKey,
}) => {
  const a = await apiCreateItem(projectKey, "E2E 链保持一");
  await apiCall("PATCH", `/api/items/${a}`, {
    startDate: d(-2),
    dueDate: d(0),
  });
  await apiCreateItem(projectKey, "E2E 链保持二");

  const writes: string[] = [];
  page.on("request", (r) => {
    const m = r.method();
    if (m === "POST" || m === "PATCH" || m === "PUT" || m === "DELETE") {
      const u = r.url();
      // 排除测试自身的建票请求之外的写(开链期间不应有)
      if (u.includes("/api/items") || u.includes("/dependencies"))
        writes.push(`${m} ${u}`);
    }
  });

  await page.goto(`/p/${projectKey}/gantt`);
  await pickAll(page);
  await page.getByTestId("gantt-board-chain").click();
  await expect(page.getByTestId(`gantt-bar-${projectKey}-2`)).toBeVisible();
  writes.length = 0; // 丢掉开链前的建票期写

  // 刷新后开关仍开(会话内持久)
  await page.reload();
  await pickAll(page);
  await expect(page.getByTestId("gantt-bar-2")).toHaveCount(0); // 防止误断言:编号带 key
  await expect(page.getByTestId(`gantt-bar-${projectKey}-2`)).toBeVisible();

  // 全程零写入:没有 PATCH item、没有依赖边新建
  expect(writes).toEqual([]);
});
