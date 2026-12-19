// 0106:组完成时未完成 item 处置——Done 留组;非终态按 0105 决策树进目标组,可覆写回 Backlog
// 先完成组(组先行),处置弹窗列出非终态成员;0109:进「组名」/进 Backlog(显式回池落库)
import { expect, test } from "./support/fixtures";
import {
  apiAssignMe,
  apiCall,
  apiCreateItem,
  apiCreateSprint,
} from "./support/helpers";

/** 建组并置定状态 */
async function group(
  key: string,
  name: string,
  status: string,
): Promise<string> {
  const gid = await apiCreateSprint(key, name);
  if (status === "active" || status === "completed") {
    await apiCall(
      "POST",
      `/api/projects/${key}/groups/${gid}/actions/start`,
      {},
    );
    if (status === "completed") {
      await apiCall(
        "POST",
        `/api/projects/${key}/groups/${gid}/actions/complete`,
        {},
      );
    }
  }
  return gid;
}

/** 建 item 并挂组 */
async function member(key: string, title: string, gid: string): Promise<void> {
  await apiCall("POST", `/api/projects/${key}/items`, {
    title,
    sprintId: gid,
    estimateValue: "3",
    estimateUnit: "hour",
  }); // YPJ-216 拉入需预估
}

/** 完成组并回到组详情页(处置弹窗所在) */
async function completeAndOpen(
  page: import("@playwright/test").Page,
  key: string,
  gid: string,
) {
  // 处置弹窗只在 UI 完成流(doComplete)出现——API 完成不触发;
  // planned 态无「完成」出边按钮(0097 按钮=当前状态出边),先 API 激活;
  // 0237:目标接盘组已 active → 本启动为显式并行(closeActive=false,不动接盘组)
  await apiCall("POST", `/api/projects/${key}/groups/${gid}/actions/start`, {
    closeActive: false,
  });
  await page.goto(`/p/${key}/sprint/${gid}`);
  await page.getByRole("button", { name: /完成 Sprint/ }).click();
  // 0110:非终态成员 → 直接弹处置;全 Done → 确认弹窗须再点确认
  const confirmBtn = page.getByRole("button", { name: "确认完成" });
  try {
    await confirmBtn.click({ timeout: 3000 });
  } catch {
    /* 处置弹窗路径,无确认步 */
  }
}

test("完成组→处置弹窗列出非终态成员(Done 不列),默认全转入单进行中目标组", async ({
  page,
  projectKey,
}) => {
  const doneGid = await group(projectKey, "冲刺A", "planned");
  await member(projectKey, "待办成员", doneGid);
  await member(projectKey, "进行中成员", doneGid);
  const todoId = await apiCall<{ itemId: string }>(
    "POST",
    `/api/projects/${projectKey}/items`,
    {
      title: "终态成员",
      sprintId: doneGid,
      estimateValue: "3",
      estimateUnit: "hour",
    }, // YPJ-216
  ).then((r) => r.itemId);
  // 终态化:迁移到 FINAL 状态(取项目 statuses 的 FINAL 项)
  const proj = await apiCall<{
    statuses: { statusId: string; statusType: string }[];
  }>("GET", `/api/projects/${projectKey}`);
  const finalId = proj.statuses.find((s) => s.statusType === "FINAL")!.statusId;
  await apiAssignMe(todoId);
  await apiCall("PATCH", `/api/items/${todoId}`, { statusItemId: finalId });
  const targetGid = await group(projectKey, "接盘B", "active");

  await completeAndOpen(page, projectKey, doneGid);
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  // Done 不列;两个非终态列出行
  await expect(dialog.getByText("完成成员")).toHaveCount(0);
  await expect(dialog.getByText("待办成员")).toBeVisible();
  await expect(dialog.getByText("进行中成员")).toBeVisible();
  await expect(dialog.getByText(/转入进行中的「接盘B」/)).toBeVisible();

  // 等处置的组 items 刷新响应(处置是逐个异步 PUT,导航过早会中断)
  // YPJ-582 S2(返工):处置后刷新走组页聚合端点(旧的 /groups/doneGid/items 已不在回刷路径上)
  const refreshed = page.waitForResponse((r) =>
    r.url().includes(`/api/projects/${projectKey}/groups/${doneGid}/page`),
  );
  await dialog.getByRole("button", { name: "进「接盘B」" }).click();
  await refreshed;
  await expect(dialog).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  // 目标组看板可见转入的 item;Done 留在冲刺A 历史行
  await page.goto(`/p/${projectKey}`);
  await expect(page.getByText("待办成员")).toBeVisible();
  await expect(page.getByText("进行中成员")).toBeVisible();
  await page.goto(`/p/${projectKey}/sprint/${doneGid}`);
  // 0109 缺口断言:完成组页只显示 Done 成员,被转出的非终态成员不再出现
  // 断言 item 链接而非全页文本:时间线 caption 会留 +- 历史行,被转出成员的 caption 合法存在(YPJ-284)
  await expect(page.getByRole("link", { name: "终态成员" })).toBeVisible();
  await expect(page.getByRole("link", { name: "待办成员" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "进行中成员" })).toHaveCount(0);
});

// 0108:重开 = 撤销内部收尾判断(timed 模板 completed→active;确认制;纯状态迁移)
test("重开组——completed 回 active 可拉入,再完成走现行确认(0108)", async ({
  page,
  projectKey,
}) => {
  const gid = await group(projectKey, "冲刺R", "planned");
  await member(projectKey, "重开成员", gid);
  // 先完成:非终态成员经处置转出(复用既有 UI 完成流)
  await completeAndOpen(page, projectKey, gid);
  const disp = page.getByRole("dialog");
  // YPJ-582 S2(返工):处置后刷新走组页聚合端点(旧的 /groups/gid/items 已不在回刷路径上)
  const refreshed = page.waitForResponse((r) =>
    r.url().includes(`/api/projects/${projectKey}/groups/${gid}/page`),
  );
  // 0109:无其它组 → 主按钮=进「新建组名」(内插名),用前缀匹配
  await disp.getByRole("button", { name: /进「/ }).click();
  await refreshed;
  await expect(disp).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  await expect(page.getByText(/此 Sprint 已完成/)).toBeVisible();

  // 重开:低显著按钮 → 确认弹窗 → 回 active
  await page.getByRole("button", { name: /重开/ }).click();
  const confirmDlg = page.getByRole("dialog");
  await expect(confirmDlg).toBeVisible();
  await expect(confirmDlg.getByText(/撤销完成态/)).toBeVisible();
  await confirmDlg.getByRole("button", { name: "确认重开" }).click();
  await expect(confirmDlg).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  // active 形态:完成按钮回归,历史 banner 消失
  await expect(
    page.getByRole("button", { name: "✓ 完成 Sprint" }),
  ).toBeVisible();
  await expect(page.getByText(/此 Sprint 已完成/)).toHaveCount(0);

  // 再完成:组成员已处置转出(空组),无处置步(D5)直落历史
  await page.getByRole("button", { name: "✓ 完成 Sprint" }).click();
  await page.getByRole("button", { name: "确认完成" }).click();
  await expect(page.getByText(/此 Sprint 已完成/)).toBeVisible();
});

// spec 0200:退回(backward 出边,active→planned)——低显著按钮 + 确认制双闸;纯状态迁移
test("退回计划——active 出边全量渲染,确认后回 planned 只剩开始", async ({
  page,
  projectKey,
}) => {
  const gid = await group(projectKey, "冲刺B", "active");
  await member(projectKey, "退回成员", gid);
  await page.goto(`/p/${projectKey}/sprint/${gid}`);
  // active 出边全量:完成(contained)+ 退回(outlined,0200 新增,不再排除 backward)
  await expect(
    page.getByRole("button", { name: "✓ 完成 Sprint" }),
  ).toBeVisible();
  const backBtn = page.getByRole("button", { name: "← 退回计划" });
  await expect(backBtn).toBeVisible();
  await backBtn.click();
  const confirmDlg = page.getByRole("dialog");
  await expect(confirmDlg).toBeVisible();
  await expect(confirmDlg.getByText(/回到规划中/)).toBeVisible();
  await confirmDlg.getByRole("button", { name: "确认退回" }).click();
  await expect(confirmDlg).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  // planned 形态:退回按钮消失,开始按钮回归(成员不动,仍在本组;锚 link 避开组历史日志同文案行)
  await expect(backBtn).toHaveCount(0);
  await expect(
    page.getByRole("button", { name: "▶ 开始 Sprint" }),
  ).toBeVisible();
  await expect(page.getByRole("link", { name: "退回成员" })).toBeVisible();
});

test("处置覆写回 Backlog→该 item 入池,其余转入目标组", async ({
  page,
  projectKey,
}) => {
  const gid = await group(projectKey, "冲刺A2", "planned");
  await member(projectKey, "转入A2", gid);
  await member(projectKey, "回池A2", gid);
  await group(projectKey, "接盘B2", "active");

  await completeAndOpen(page, projectKey, gid);
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  // 0107:行内显式按钮替换 checkbox;摘要行常驻(默认全转入,无警示)
  await expect(
    dialog.getByText(/将转入「接盘B2」 2 个;回 Backlog 0 个/),
  ).toBeVisible();
  // 覆写「回池A2」:点行内「回 Backlog」按钮 → 行进警示态 + 摘要变警示色计数
  await dialog.getByRole("button", { name: `回 Backlog 回池A2` }).click();
  await expect(dialog.getByText("将回 Backlog")).toBeVisible();
  await expect(
    dialog.getByText(/将转入「接盘B2」 1 个;回 Backlog 1 个/),
  ).toBeVisible();
  await dialog.getByRole("button", { name: "进「接盘B2」" }).click();
  await expect(dialog).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);

  // 转入项在目标组看板;回池项在 Backlog
  await page.goto(`/p/${projectKey}`);
  await expect(page.getByText("转入A2")).toBeVisible();
  await page.goto(`/p/${projectKey}/backlog`);
  await expect(page.getByText("回池A2")).toBeVisible();
});

test("S3 型目标:完成组时无进行中/计划中→弹窗默认新建名→创建并激活", async ({
  page,
  projectKey,
}) => {
  const gid = await group(projectKey, "冲刺A3", "planned");
  await member(projectKey, "遗孤 item", gid);
  // 完成后项目内无其它非完成组(A3 自己已完成)
  await completeAndOpen(page, projectKey, gid);
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await expect(dialog.getByText(/将新建组「Sprint 2」并激活/)).toBeVisible();
  await dialog.getByRole("button", { name: "进「Sprint 2」" }).click();
  await expect(dialog).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  await page.goto(`/p/${projectKey}`);
  await expect(page.getByText("遗孤 item")).toBeVisible();
});

test("进 Backlog→非终态成员显式回池落库(0109),完成组页仅 Done", async ({
  page,
  projectKey,
}) => {
  const gid = await group(projectKey, "冲刺A4", "planned");
  await member(projectKey, "兜底 item", gid);
  await completeAndOpen(page, projectKey, gid);
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await dialog.getByRole("button", { name: "进 Backlog" }).click();
  await expect(dialog).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);

  await page.goto(`/p/${projectKey}/backlog`);
  await expect(page.getByText("兜底 item")).toBeVisible();
  // 0109:完成组页不再显示已回池的非终态成员
  await page.goto(`/p/${projectKey}/sprint/${gid}`);
  await expect(page.getByText("兜底 item")).toHaveCount(0);
});

test("无非终态成员→现行确认框,无处置步", async ({ page, projectKey }) => {
  const gid = await group(projectKey, "冲刺A5", "planned");
  await member(projectKey, "终态独苗", gid);
  const proj = await apiCall<{
    statuses: { statusId: string; statusType: string }[];
  }>("GET", `/api/projects/${projectKey}`);
  const finalId = proj.statuses.find((s) => s.statusType === "FINAL")!.statusId;
  const items = await apiCall<{ itemId: string; title: string }[]>(
    "GET",
    `/api/projects/${projectKey}/groups/${gid}/items`,
  );
  await apiAssignMe(items[0].itemId);
  await apiCall("PATCH", `/api/items/${items[0].itemId}`, {
    statusItemId: finalId,
  });

  await completeAndOpen(page, projectKey, gid);
  // 组已完成直接落历史(无处置弹窗)
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.getByText(/此 Sprint 已完成/)).toBeVisible();
});
