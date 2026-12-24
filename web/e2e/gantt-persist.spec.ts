// YPJ-267(spec 0411):甘特视图状态按项目 key 持久(localStorage,对齐表格 YPJ-127)
import { expect, test } from "./support/fixtures";
import { apiAssignMe, apiCall, apiCreateItem } from "./support/helpers";

const d = (offset: number) => {
  const t = new Date();
  t.setDate(t.getDate() + offset);
  const p = (n: number) => String(n).padStart(2, "0");
  return `${t.getFullYear()}-${p(t.getMonth() + 1)}-${p(t.getDate())}`;
};

async function pickScope(page: import("@playwright/test").Page, label: string) {
  await expect(async () => {
    if (
      await page
        .getByRole("listbox")
        .isVisible()
        .catch(() => false)
    )
      await page.keyboard.press("Escape");
    await page.getByTestId("gantt-scope").click();
    await page.getByRole("option", { name: label }).click();
    await expect(page.getByRole("listbox")).toBeHidden();
  }).toPass({ timeout: 15_000 });
}

test("E1 范围按项目持久:刷新保持,且落在项目键(非 sessionStorage)(YPJ-267)", async ({
  page,
  projectKey,
}) => {
  const a = await apiCreateItem(projectKey, "E2E 持久 票一");
  await apiAssignMe(a);
  await apiCall("PATCH", `/api/items/${a}`, {
    startDate: d(-2),
    dueDate: d(0),
  });

  await page.goto(`/p/${projectKey}/gantt`);
  await pickScope(page, "全部");
  // 等数据加载完(rows 非空才渲染甘特面板)
  await expect(page.getByTestId("gantt-scroll")).toBeVisible({
    timeout: 15_000,
  });

  // 写到项目键(落盘经 effect,异步 → 轮询)
  await expect
    .poll(
      async () =>
        page.evaluate(
          (k) => localStorage.getItem(`yz-gantt-view:${k}`),
          projectKey,
        ),
      { timeout: 10_000 },
    )
    .not.toBeNull();
  const raw = await page.evaluate(
    (k) => localStorage.getItem(`yz-gantt-view:${k}`),
    projectKey,
  );
  expect(JSON.parse(raw!).scope).toBe("all");
  // 旧会话键不再承载 state(只作迁移回退)
  const legacy = await page.evaluate(() =>
    sessionStorage.getItem("gantt.view"),
  );
  expect(legacy).toBeNull();

  // 手测回归(2026-12-24):连点两次放大 → view.zoom 落最后一档且与 ppd 一致(不被旧闭包覆回)
  const ppdOf = async () =>
    Number(
      await page.evaluate(
        (k) => localStorage.getItem(`yz-gantt-ppd:${k}`),
        projectKey,
      ),
    );
  const beforeZoom = await ppdOf();
  await page.getByTestId("gantt-zoom-in").click();
  await expect.poll(ppdOf).toBeGreaterThan(beforeZoom);
  const afterFirst = await ppdOf();
  await page.getByTestId("gantt-zoom-in").click();
  await expect.poll(ppdOf).toBeGreaterThan(afterFirst);
  const lastPpd = await ppdOf();
  await expect
    .poll(
      async () =>
        JSON.parse(
          (await page.evaluate(
            (k) => localStorage.getItem(`yz-gantt-view:${k}`),
            projectKey,
          )) ?? "{}",
        ).zoom,
      { timeout: 10_000 },
    )
    .toBeCloseTo(lastPpd, 5);

  // 刷新后仍是「全部」且缩放保持最后一档
  await page.reload();
  await expect(page.getByText("E2E 持久 票一")).toBeVisible();
  await expect(page.getByTestId("gantt-scope")).toHaveText("全部");
  expect(
    JSON.parse(
      (await page.evaluate(
        (k) => localStorage.getItem(`yz-gantt-view:${k}`),
        projectKey,
      )) ?? "{}",
    ).zoom,
  ).toBeCloseTo(lastPpd, 5);

  // 键按项目隔离:另一个 key 的键不存在/不同
  const other = await page.evaluate(
    (k) => localStorage.getItem(`yz-gantt-view:${k}`),
    `${projectKey}-OTHER`,
  );
  expect(other).toBeNull();
});

test("E2 已完成开合按项目持久:手动收起后刷新仍收起(YPJ-267)", async ({
  page,
  projectKey,
}) => {
  const statuses = (
    await apiCall<{ statuses: { statusId: string; name: string }[] }>(
      "GET",
      `/api/projects/${projectKey}`,
    )
  ).statuses;
  const wipId = statuses.find((s) => s.name === "In Progress")!.statusId;
  const finalId = statuses[statuses.length - 1].statusId;
  const done = await apiCreateItem(projectKey, "E2E 持久 完成票");
  await apiAssignMe(done);
  await apiCall("PATCH", `/api/items/${done}`, {
    startDate: d(-4),
    dueDate: d(-2),
  });
  await apiCall("PATCH", `/api/items/${done}`, { statusItemId: wipId });
  await apiCall("PATCH", `/api/items/${done}`, { statusItemId: finalId });

  await page.goto(`/p/${projectKey}/gantt`);
  await pickScope(page, "全部");
  const grp = page.getByTestId("gantt-completed-group");
  await expect(grp).toBeVisible();
  const row = page
    .locator(`a[aria-label="${projectKey}-1"]`)
    .locator("xpath=..");

  // 默认(spec 0409 尚未合入时 = 收起)→ 点开
  const before = (await grp.textContent()) ?? "";
  const expanded = before.includes("▼");
  if (!expanded) await grp.click();
  await expect(row).toBeVisible();

  // 覆盖值落项目键(异步 → 轮询)
  await expect
    .poll(
      async () =>
        page.evaluate((k) => {
          const v = localStorage.getItem(`yz-gantt-view:${k}`);
          return v
            ? (JSON.parse(v) as { showCompleted?: boolean }).showCompleted
            : null;
        }, projectKey),
      { timeout: 10_000 },
    )
    .not.toBeNull();

  // 手动收起 → 刷新仍是收起(覆盖值优先于默认)
  await grp.click();
  await expect(row).toBeHidden();
  await page.reload();
  await expect(page.getByTestId("gantt-completed-group")).toBeVisible();
  await expect(row).toBeHidden();
});
