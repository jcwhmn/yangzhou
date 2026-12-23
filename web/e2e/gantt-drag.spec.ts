// YPJ-209(spec 0404):甘特条拖拽编辑——平移/拉伸/钳制/Esc/失败回弹
import type { Page } from "@playwright/test";
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

/** 日粒度刻度间距 = 当前 pxPerDay(拖拽日对齐的换算基准)。 */
async function dayPxOf(page: Page): Promise<number> {
  return page.evaluate(() => {
    const row = document.querySelector('[data-testid="gantt-row-day"]');
    if (!row || row.children.length < 2) return 0;
    const l = (el: Element) =>
      parseFloat((el as HTMLElement).style.left || "0");
    return l(row.children[1]) - l(row.children[0]);
  });
}

async function seedItem(
  key: string,
  title: string,
  start: string,
  due: string,
): Promise<{ id: string; number: string }> {
  const id = await apiCreateItem(key, title, { estimate: true });
  await apiCall("PATCH", `/api/items/${id}`, {
    startDate: start,
    dueDate: due,
  });
  const d = await apiCall<{ number: string }>("GET", `/api/items/${id}`);
  return { id, number: d.number };
}

async function openGantt(page: Page, key: string, title: string) {
  await page.goto(`/p/${key}/gantt`);
  // 全部范围:缺省 board 会按 sprint/日期过滤,拖拽用例要的是「看得见这张票」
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
  await expect(page.getByText(title)).toBeVisible();
}

/** 拖拽:从 (x0,y) 分步移到 (x0+dx,y);分步是为了让 pointermove 累计出天数。 */
async function drag(page: Page, x0: number, y: number, dx: number) {
  await page.mouse.move(x0, y);
  await page.mouse.down();
  const steps = 6;
  for (let i = 1; i <= steps; i++) {
    await page.mouse.move(x0 + (dx * i) / steps, y);
  }
  await page.mouse.up();
}

test("E1 拖条身平移:两端同移、Estimate 不变(YPJ-209)", async ({
  page,
  projectKey,
}) => {
  const { id, number } = await seedItem(
    projectKey,
    "E2E 拖拽平移",
    "2031-01-06T09:00",
    "2031-01-08T18:00",
  );
  await openGantt(page, projectKey, "E2E 拖拽平移");
  const ppd = await dayPxOf(page);
  expect(ppd).toBeGreaterThan(4);

  const bar = page.getByTestId(`gantt-bar-${number}`);
  const box = (await bar.boundingBox())!;
  await drag(page, box.x + box.width / 2, box.y + box.height / 2, 2 * ppd);

  // UI:条整体右移 2 天
  await expect
    .poll(async () => (await bar.boundingBox())!.x, { timeout: 10_000 })
    .toBeGreaterThan(box.x + ppd);

  // 数据:start/due 同 +2 天(时分保留),Estimate 不动
  const after = await apiCall<{
    startDate: string;
    dueDate: string;
    estimateValue: number | null;
    estimateUnit: string | null;
  }>("GET", `/api/items/${id}`);
  expect(after.startDate).toBe("2031-01-08T09:00");
  expect(after.dueDate).toBe("2031-01-10T18:00");
  expect(after.estimateValue).toBe(3);
  expect(after.estimateUnit).toBe("hour");
});

test("E2 拖右端改 due:due 变、反推 Estimate 带 warnings toast(YPJ-209)", async ({
  page,
  projectKey,
}) => {
  const { id, number } = await seedItem(
    projectKey,
    "E2E 拖拽拉伸",
    "2031-02-03T09:00",
    "2031-02-05T18:00",
  );
  await openGantt(page, projectKey, "E2E 拖拽拉伸");
  const ppd = await dayPxOf(page);
  expect(ppd).toBeGreaterThan(4);

  const bar = page.getByTestId(`gantt-bar-${number}`);
  const box = (await bar.boundingBox())!;
  expect(box.width).toBeGreaterThan(30); // 两端 8px 热区需条够宽
  // 右端热区:条右边界内 4px
  await drag(page, box.x + box.width - 4, box.y + box.height / 2, ppd);

  await expect(page.getByTestId("gantt-drag-toast")).toBeVisible({
    timeout: 10_000,
  });
  const after = await apiCall<{ startDate: string; dueDate: string }>(
    "GET",
    `/api/items/${id}`,
  );
  expect(after.startDate).toBe("2031-02-03T09:00"); // 左端不动
  expect(after.dueDate).toBe("2031-02-06T18:00");
});

test("E3 拖左端越界钳制:start 不越过 due(YPJ-209)", async ({
  page,
  projectKey,
}) => {
  const { id, number } = await seedItem(
    projectKey,
    "E2E 拖拽钳制",
    "2031-03-03T09:00",
    "2031-03-05T18:00",
  );
  await openGantt(page, projectKey, "E2E 拖拽钳制");
  const ppd = await dayPxOf(page);
  expect(ppd).toBeGreaterThan(4);

  const bar = page.getByTestId(`gantt-bar-${number}`);
  const box = (await bar.boundingBox())!;
  expect(box.width).toBeGreaterThan(30);
  // 左端热区 + 拖 6 天(远超 2 天跨度)→ 钳到 due 当日
  await drag(page, box.x + 4, box.y + box.height / 2, 6 * ppd);

  const after = await apiCall<{ startDate: string; dueDate: string }>(
    "GET",
    `/api/items/${id}`,
  );
  expect(after.dueDate).toBe("2031-03-05T18:00");
  expect(after.startDate).toBe("2031-03-05T18:00"); // 钳制:同日合法
});

test("E4 Esc 取消拖拽:日期不变、无 PATCH(YPJ-209)", async ({
  page,
  projectKey,
}) => {
  const { id, number } = await seedItem(
    projectKey,
    "E2E 拖拽取消",
    "2031-04-07T09:00",
    "2031-04-09T18:00",
  );
  await openGantt(page, projectKey, "E2E 拖拽取消");
  const ppd = await dayPxOf(page);
  expect(ppd).toBeGreaterThan(4);

  let patched = false;
  page.on("request", (r) => {
    if (r.method() === "PATCH" && r.url().includes(`/api/items/${id}`))
      patched = true;
  });

  const bar = page.getByTestId(`gantt-bar-${number}`);
  const box = (await bar.boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(
    box.x + box.width / 2 + 2 * ppd,
    box.y + box.height / 2,
    { steps: 6 },
  );
  await page.keyboard.press("Escape");
  await page.mouse.up();

  const after = await apiCall<{ startDate: string; dueDate: string }>(
    "GET",
    `/api/items/${id}`,
  );
  expect(after.startDate).toBe("2031-04-07T09:00");
  expect(after.dueDate).toBe("2031-04-09T18:00");
  expect(patched).toBe(false);
});

test("E5 PATCH 失败回弹 + 错误提示(YPJ-209)", async ({ page, projectKey }) => {
  const { id, number } = await seedItem(
    projectKey,
    "E2E 拖拽失败",
    "2031-05-05T09:00",
    "2031-05-07T18:00",
  );
  await page.route("**/api/items/*", async (route) => {
    if (route.request().method() === "PATCH")
      return route.fulfill({
        status: 500,
        contentType: "application/json",
        body: JSON.stringify({ code: "INTERNAL", message: "模拟失败" }),
      });
    return route.continue();
  });
  await openGantt(page, projectKey, "E2E 拖拽失败");
  const ppd = await dayPxOf(page);
  expect(ppd).toBeGreaterThan(4);

  const bar = page.getByTestId(`gantt-bar-${number}`);
  const box = (await bar.boundingBox())!;
  await drag(page, box.x + box.width / 2, box.y + box.height / 2, 2 * ppd);

  await expect(page.getByTestId("gantt-drag-toast")).toBeVisible({
    timeout: 10_000,
  });
  // 回弹:条位回到原处(几何不变,服务端也没改)
  const afterBox = (await bar.boundingBox())!;
  expect(Math.abs(afterBox.x - box.x)).toBeLessThan(2);
  const after = await apiCall<{ startDate: string }>("GET", `/api/items/${id}`);
  expect(after.startDate).toBe("2031-05-05T09:00");
});
