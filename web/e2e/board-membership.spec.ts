// YPJ-144(spec 0099)起步,0117 收窄:无组(S0)用例需真 S0 项目(无 level-1 类型)——拉入=置标记;
// 有组用例:拉入=挂 active/planned+激活(见有 active 例)。fixture 默认补种 sprint 类型,故 S0 用例走 test.use
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem, apiCreateSprint } from "./support/helpers";

test.describe("无组S0——拉入置标记语义", () => {
  test.use({ s0: true });

  test("backlog 行拉入入板_看板路由可见_卡片退回复原", async ({
    page,
    projectKey,
  }) => {
    await apiCreateItem(projectKey, "BM 拉入 item");
    await page.goto(`/p/${projectKey}/backlog`);
    await page.getByRole("button", { name: "拉入看板" }).first().click();
    // 离开 backlog(工作集)
    await expect(page.getByText("BM 拉入 item")).toHaveCount(0);
    // 看板独立路由可见(方案A 下无组项目根页落 backlog,执行面在 /board)
    await page.goto(`/p/${projectKey}/board`);
    await expect(page.getByText("BM 拉入 item")).toBeVisible();
    // 卡片退回 → 回 backlog
    const put1 = page.waitForResponse(
      (r) =>
        r.url().includes("/board-membership") && r.request().method() === "PUT",
    );
    await page.getByRole("button", { name: "退回 Backlog" }).click();
    await put1; // 点击后立即 goto 会中止在途 PUT(handler 是 fire-and-forget),先等落库
    await page.goto(`/p/${projectKey}/backlog`);
    await expect(page.getByText("BM 拉入 item")).toBeVisible();
  });

  test("看板页拉入对话框——多选拉入", async ({ page, projectKey }) => {
    await apiCreateItem(projectKey, "BM 对话框 item");
    await page.goto(`/p/${projectKey}/board`);
    await page.getByRole("button", { name: "拉入看板" }).click();
    // sprint 同款对话框(List+Checkbox):勾选候选行
    await page
      .locator("li", { hasText: "BM 对话框 item" })
      .getByRole("checkbox")
      .click();
    await page.getByRole("button", { name: "完成" }).click();
    const dialog = page.getByRole("dialog");
    await expect(dialog).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235); // MUI 淡出期吞点击,先等关
    await expect(page.getByText("BM 对话框 item")).toBeVisible();
  });
});

test("双active sprint——拉入弹组选择器_选组入组(YPJ-496/spec 0302)", async ({
  page,
  projectKey,
}) => {
  const item = await apiCreateItem(projectKey, "BM 双sprint item", {
    estimate: true,
  });
  const s1 = await apiCreateSprint(projectKey, "BM S1");
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${s1}/actions/start`,
    {},
  );
  const s2 = await apiCreateSprint(projectKey, "BM S2");
  // YPJ-116:已有 active 时并行开新需显式 closeActive=false
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${s2}/actions/start`,
    {
      closeActive: false,
    },
  );
  await page.goto(`/p/${projectKey}/backlog`);
  const put = page.waitForResponse(
    (r) =>
      r.url().includes("/board-membership") && r.request().method() === "PUT",
  );
  await page.getByRole("button", { name: "拉入看板" }).first().click();
  // 多 active → 弹「放入哪个组」(SprintPickDialog),不弹则单 active 回归口径会被本用例抓住
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText("放入哪个组")).toBeVisible();
  await dialog.getByRole("button", { name: "BM S2" }).click();
  const req = await put;
  // 选中后带显式 groupId 调既有端点
  expect(JSON.parse(req.request().postData()!)).toMatchObject({
    onBoard: true,
    groupId: s2,
  });
  // 票进所选 sprint
  await page.goto(`/p/${projectKey}/sprint/${s2}`);
  await expect(
    page.getByRole("link", { name: "BM 双sprint item" }),
  ).toBeVisible();
});

test("有 active sprint——拉入同时挂 sprint_退回清成员", async ({
  page,
  projectKey,
}) => {
  const item = await apiCreateItem(projectKey, "BM 冲刺 item", {
    estimate: true,
  }); // 拉入自动挂 active sprint,守卫需预估
  const sprintId = await apiCreateSprint(projectKey, "BM Sprint");
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprintId}/actions/start`,
    {},
  );
  await page.goto(`/p/${projectKey}/backlog`);
  const put2 = page.waitForResponse(
    (r) =>
      r.url().includes("/board-membership") && r.request().method() === "PUT",
  );
  await page.getByRole("button", { name: "拉入看板" }).first().click();
  await put2; // 同上:先等 PUT 落库再导航
  // 拉入 = 同时挂最早 active sprint:sprint 页成员可见
  await page.goto(`/p/${projectKey}/sprint/${sprintId}`);
  // spec 0234(YPJ-363):成员行按链接取——组时间线 caption 含同标题,全页 getByText 必撞(strict mode)
  await expect(page.getByRole("link", { name: "BM 冲刺 item" })).toBeVisible();
  // 看板退回 → 成员行清(重回 backlog)
  await page.goto(`/p/${projectKey}/board`);
  const put3 = page.waitForResponse(
    (r) =>
      r.url().includes("/board-membership") && r.request().method() === "PUT",
  );
  await page.getByRole("button", { name: "退回 Backlog" }).click();
  await put3; // 同上
  await page.goto(`/p/${projectKey}/sprint/${sprintId}`);
  await expect(page.getByRole("link", { name: "BM 冲刺 item" })).toHaveCount(0);
  await page.goto(`/p/${projectKey}/backlog`);
  await expect(page.getByText("BM 冲刺 item")).toBeVisible();
});
