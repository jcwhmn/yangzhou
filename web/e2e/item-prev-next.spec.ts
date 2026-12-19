// YPJ-257(spec 0168):详情页桶内前后导航——切换、边界 Snackbar 提示
import { expect, test } from "@playwright/test";
import { config } from "./config";
import { apiToken, assertNotKicked, patchContext } from "./support/helpers";

// spec 0272(YPJ-401):导航后等根壳水合完成(本文件不用 support/fixtures)
test.beforeEach(({ page }) => patchContext(page.context()));

// spec 0243:被测会话被踢时给出显式信号(afterEach 兜住 goto 后异步跳转的窗口)
test.afterEach(({ page }) => assertNotKicked(page));

test("257 边界 Snackbar", async ({ page, request }) => {
  // spec 0240:复用共享 token,避免并行用例各自登录互踢
  const token = await apiToken();
  const proj = await request.post(`${config.apiURL}/api/projects`, {
    headers: { Authorization: `Bearer ${token}` },
    data: {
      name: "P257",
      key: "P" + Date.now().toString(36).toUpperCase().slice(-6),
    },
  });
  const p = await proj.json();
  const key = p.key ?? p.projectKey;
  const mk = (title: string) =>
    request
      .post(`${config.apiURL}/api/projects/${key}/items`, {
        headers: { Authorization: `Bearer ${token}` },
        data: { title },
      })
      .then((r) => r.json());
  const [a, b] = [await mk("票一"), await mk("票二")];
  const on = (itemId: string) =>
    request.put(`${config.apiURL}/api/items/${itemId}/board-membership`, {
      headers: { Authorization: `Bearer ${token}` },
      data: { onBoard: true },
    });
  await on(a.itemId);
  await on(b.itemId);
  await page.goto("/login");
  await page.evaluate((t) => localStorage.setItem("yz-token", t), token);
  await page.addInitScript(() => {
    (window as any).__kd = [];
    window.addEventListener("keydown", (e) =>
      (window as any).__kd.push(`${e.key}@${(e.target as Element).tagName}`),
    );
  });
  await page.goto(`/p/${key}/i/${a.number}`);
  assertNotKicked(page); // spec 0243:注入 token 后落 /login = 会话被踢
  await expect(page.getByLabel("标题")).toBeVisible();
  // YPJ-584:带收/展开钮时面包屑不得折叠成 ellipsis —— MUI 把 children 都算进 maxItems=3,
  // 钮子若塞回 Breadcrumbs 内部，「首页/项目名」会被折成 ...
  const crumb = page.locator('nav[aria-label="breadcrumb"]');
  await expect(crumb).not.toContainText("…");
  await expect(crumb.getByRole("link", { name: p.name })).toBeVisible();
  await expect(crumb.getByText(a.number.toUpperCase())).toBeVisible();
  await expect(page.getByText("1 / 2")).toBeVisible({ timeout: 10000 });
  await page.keyboard.press("Control+ArrowLeft");
  await expect(page.getByText("已经是第一条")).toBeVisible({ timeout: 5000 });
  await page.keyboard.press("Control+ArrowRight"); // 翻到第 2 票(最后一票)
  await expect(page.getByText("2 / 2")).toBeVisible({ timeout: 10000 });
  await page.keyboard.press("Control+ArrowRight");
  await expect(page.getByText("已经是最后一条")).toBeVisible({ timeout: 5000 });
});

// YPJ-277(spec 0204):导航同谓词改集合过滤——多选选集下计数与切换只在选集票间
test("277 导航同谓词:多选过滤下只在选集内切换", async ({ page, request }) => {
  // spec 0240:复用共享 token,避免并行用例各自登录互踢
  const token = await apiToken();
  const H = { Authorization: `Bearer ${token}` };
  const meId = (
    await (
      await request.get(`${config.apiURL}/api/members/me`, { headers: H })
    ).json()
  ).memberId;
  await request.post(`${config.apiURL}/api/members`, {
    headers: H,
    data: { displayName: "甲277导航" },
  });
  const jia = (
    (await (
      await request.get(`${config.apiURL}/api/members`, { headers: H })
    ).json()) as { memberId: string; displayName: string }[]
  ).find((m) => m.displayName === "甲277导航");
  const proj = await request.post(`${config.apiURL}/api/projects`, {
    headers: H,
    data: {
      name: "P277",
      key: "P" + Date.now().toString(36).toUpperCase().slice(-6),
    },
  });
  const p = await proj.json();
  const key = p.key ?? p.projectKey;
  await request.post(`${config.apiURL}/api/projects/${key}/members`, {
    headers: H,
    data: { memberId: jia!.memberId },
  });
  const mk = (title: string) =>
    request
      .post(`${config.apiURL}/api/projects/${key}/items`, {
        headers: H,
        data: { title },
      })
      .then((r) => r.json());
  const [a, b, c] = [await mk("票一"), await mk("票二"), await mk("票三")];
  const asg = (itemId: string, memberId: string) =>
    request.put(`${config.apiURL}/api/items/${itemId}/assignee`, {
      headers: H,
      data: { assigneeItemId: memberId },
    });
  await asg(a.itemId, meId);
  await asg(b.itemId, jia!.memberId); // c 不指派(多选集应滤掉)
  const on = (itemId: string) =>
    request.put(`${config.apiURL}/api/items/${itemId}/board-membership`, {
      headers: H,
      data: { onBoard: true },
    });
  await on(a.itemId);
  await on(b.itemId);
  await on(c.itemId);

  await page.goto("/login");
  await page.evaluate((t) => localStorage.setItem("yz-token", t), token);
  // 看板上点 chip 多选(不预置 localStorage,走真实交互路径)
  await page.goto(`/p/${key}`);
  assertNotKicked(page); // spec 0243
  const chips = page.getByTestId("filter-chips");
  await expect(page.getByText("票一")).toBeVisible();
  await chips.getByRole("button", { name: "👤 me", exact: true }).click();
  await chips
    .getByRole("button", { name: "👤 甲277导航", exact: true })
    .click();
  await expect(page.getByText("票三")).toHaveCount(0); // 未指派票被滤掉

  await page.goto(`/p/${key}/i/${a.number}`);
  assertNotKicked(page); // spec 0243:注入 token 后落 /login = 会话被踢
  await expect(page.getByLabel("标题")).toBeVisible();
  await expect(page.getByText("1 / 2")).toBeVisible({ timeout: 10000 });
  await page.keyboard.press("Control+ArrowRight");
  await expect(page.getByText("2 / 2")).toBeVisible({ timeout: 10000 });
  await page.keyboard.press("Control+ArrowRight");
  await expect(page.getByText("已经是最后一条")).toBeVisible({ timeout: 5000 });
  await page.keyboard.press("Control+ArrowLeft");
  await expect(page.getByText("1 / 2")).toBeVisible({ timeout: 10000 });
});
