// 看板与 item 详情:建项/评论/状态/日期/优先级/依赖/回收站/过滤/错误浮出
import { expect } from "./support/fixtures";
import { test } from "./support/fixtures";
import {
  apiAddPoolMember,
  apiAssignMe,
  apiCall,
  apiCreateItem,
  apiCreateMember,
  apiCreateSprint,
  expectDate,
  fillDate,
} from "./support/helpers";

test("建 item → 详情 → 评论 → 指派 → 状态 QA → 活动日志 @smoke", async ({
  page,
  projectKey,
}) => {
  await page.goto(`/p/${projectKey}/backlog`);
  await page.getByPlaceholder("新建 item").fill("E2E 冒烟 item");
  await page.getByRole("button", { name: "新建 ITEM" }).click();
  await page.getByText("E2E 冒烟 item").first().click();

  await expect(page.getByText("分配", { exact: true })).toBeVisible(); // 头部分配入口(YPJ-6)
  await page.getByPlaceholder("写评论…").fill("E2E 冒烟评论");
  await page.getByRole("button", { name: "发送" }).click();
  await expect(page.getByText("E2E 冒烟评论")).toBeVisible();

  // 头部入口 → Popover 指派 me
  await page.getByText("分配", { exact: true }).click();
  const pop = page.locator(".MuiPopover-paper");
  await expect(pop).toBeVisible();
  await pop
    .locator("[data-testid=cand-row]", { hasText: "me" })
    .getByRole("button", { name: "指派", exact: true })
    .click();
  await expect(pop).toBeHidden();
  await expect(page.getByText("👤 me").first()).toBeVisible();

  await page.getByRole("combobox", { name: "item 状态" }).click();
  const listbox = page.getByRole("listbox");
  await expect(listbox).toBeVisible();
  await listbox.getByRole("option", { name: "QA" }).click();
  await expect(page.getByRole("combobox", { name: "item 状态" })).toHaveValue(
    "QA",
  );
  await page.getByRole("tab", { name: "日志" }).click(); // 活动日志在页签内(YPJ-11)
  await expect(page.getByText("活动日志")).toBeVisible();
  await expect(page.getByText(/状态变更: To Do → QA/)).toBeVisible();
  // YPJ-189(spec 0199):入口链接编号化(backlog 行点击 → 地址栏编号)+ 操作人显示名(不回退 #UUID)
  await expect(page).toHaveURL(
    new RegExp(`/p/${projectKey}/i/[A-Za-z0-9]+-\\d+`),
  );
  await expect(page.getByText(/· me · 状态变更: To Do → QA/)).toBeVisible();
  await expect(
    page.getByText(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}/),
  ).toHaveCount(0);
});

test("日期与超期标识——详情设置日期,看板红标,甘特可见", async ({
  page,
  projectKey,
}) => {
  // 另造一个无日期 item:甘特「未排期」桶 length>0 才渲染,只有带日期 item 时桶不出现
  await apiCreateItem(projectKey, "E2E 未排期 item");
  // 超期 item 放进 active sprint:看板卡才有红标(无 active 时根页落 Backlog,方案A)
  const itemId = await apiCreateItem(projectKey, "E2E 超期 item", {
    estimate: true,
  });
  const sprintId = await apiCreateSprint(projectKey, "E2E Date Sprint");
  await apiCall("PUT", `/api/items/${itemId}/group-membership`, {
    groupId: sprintId,
    groupType: "sprint",
  });
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprintId}/actions/start`,
    {},
  );
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await fillDate(page, "开始日期", "2020-01-01");
  await fillDate(page, "截止日期", "2020-01-15");
  const saveResp = page.waitForResponse(
    (r) => r.url().includes("/api/items/") && r.request().method() === "PATCH",
  );
  // 保存成功后前端 load() 回拉 item(date-only 会被后端按日历填日末时刻并回填时刻框;
  // SRS v4 24h 全天窗缺省 → 日末=23:59:59.999999,时刻框显 23:59),
  // 必须等回填已渲染再录时刻,否则回填覆盖 fill(A10 同款竞态,2026-11-18 实锤)
  const reloadResp = page.waitForResponse(
    (r) =>
      // 精确匹配 item GET(subitems 等子资源 GET 也含 itemId 前缀,不能混)
      r.url().match(new RegExp(`/api/items/${itemId}$`)) !== null &&
      r.request().method() === "GET",
  );
  await page.getByRole("button", { name: "保存" }).click();
  await saveResp;
  const reload = await (await reloadResp).json();
  await expectDate(page, "开始日期", "2020-01-01");
  // YPJ-208 切片 c:时刻字段可录并随保存发出 datetime。YPJ-216 起守卫给 due 预铺任意时刻,
  // 进页时时刻框已非空,「not toHaveValue("")」会立即通过,拦不住回填 setState 晚到覆盖 fill
  // (A10 竞态新变体,2026-11-24 实锤:patch 发出守卫铺算时刻)。改为等输入框显出本轮回填值
  const backfillTime = (reload.dueDate as string | null)?.slice(11, 16) ?? "";
  const dueTimeInput = page.getByLabel("截止时刻");
  if (backfillTime) await expect(dueTimeInput).toHaveValue(backfillTime);
  await dueTimeInput.fill("12:30");
  await expect(dueTimeInput).toHaveValue("12:30");
  const patchBody = page.waitForRequest(
    (r) => r.url().includes("/api/items/") && r.method() === "PATCH",
  );
  await page.getByRole("button", { name: "保存" }).click();
  const req = await patchBody;
  expect(req.postDataJSON().dueDate).toBe("2020-01-15T12:30");
  // 看板红标(active sprint → 根页 = 看板)
  await page.goto(`/p/${projectKey}`); // 红标在板卡上(item ∈ active sprint)
  await expect(page.getByText("⚠ 超期 2020-01-15")).toBeVisible();
  // 甘特:行可见 + 未排期组存在(缺省 board 会滤掉裸 backlog item,切「全部」复现全量语义,YPJ-220)
  await page.goto(`/p/${projectKey}/gantt`);
  await page.getByTestId("gantt-scope").click();
  await page.waitForTimeout(300); // MUI Menu 淡入期吞点击,先等落定
  await page.getByRole("option", { name: "全部" }).click();
  await expect(page.getByRole("listbox")).toBeHidden();
  await expect(page.getByText("E2E 超期 item")).toBeVisible();
  await expect(page.getByText(/未排期\(/)).toBeVisible();
});

test("甘特粒度切换 + blocked 标记 + estimate 可见(YPJ-204/spec 0137)", async ({
  page,
  projectKey,
}) => {
  // 数据准备全走 API:blocker 未终态 → blocked 行有标记；被阻塞行带 estimate
  const blocker = await apiCreateItem(projectKey, "E2E 甘特依赖源");
  const blockedItem = await apiCreateItem(projectKey, "E2E 甘特被阻塞");
  await apiCall("PATCH", `/api/items/${blockedItem}`, {
    startDate: "2020-01-01",
    dueDate: "2020-01-15",
    estimateValue: 2,
    estimateUnit: "hour",
  });
  await apiCall("POST", `/api/items/${blockedItem}/dependencies`, {
    dependsOnItemId: blocker,
  });

  await page.goto(`/p/${projectKey}/gantt`);
  // 缺省 board 滤裸 item,切「全部」(YPJ-220)
  await page.getByTestId("gantt-scope").click();
  await page.waitForTimeout(300); // MUI Menu 淡入期吞点击,先等落定
  await page.getByRole("option", { name: "全部" }).click();
  await expect(page.getByRole("listbox")).toBeHidden();
  const row = page.getByText("E2E 甘特被阻塞");
  await expect(row).toBeVisible();
  await expect(page.getByTestId(`gantt-est-${projectKey}-2`)).toBeVisible();
  await expect(page.getByTestId(`gantt-blocked-${projectKey}-2`)).toBeVisible();

  // v2 轴(YPJ-219):自适应 header 日行恒在(YPJ-265);时行仅亚日工况(ppd≥200,SRS §9.3.1)——123ppd 仍不出,再放两档至 ≈277ppd 才出
  await expect(page.getByTestId("gantt-row-day")).toBeVisible();
  await page.getByTestId("gantt-zoom-in").click();
  await page.getByTestId("gantt-zoom-in").click();
  await expect(page.getByTestId("gantt-row-hour")).toHaveCount(0); // 中密度不与时行叠罗汉(YPJ-265 复验语义)
  await page.getByTestId("gantt-zoom-in").click();
  await page.getByTestId("gantt-zoom-in").click();
  await expect(page.getByTestId("gantt-row-hour")).toBeVisible();
  await expect(row).toBeVisible();
});

test("V11-S4 detail 优先级 Select 接通(P1 落库/清除)", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "E2E 优先级 item");
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByRole("combobox", { name: "优先级" }).click();
  const plist = page.getByRole("listbox");
  await plist.getByRole("option", { name: "P1" }).click();
  let saveResp = page.waitForResponse(
    (r) => r.url().includes("/api/items/") && r.request().method() === "PATCH",
  );
  await page.getByRole("button", { name: "保存" }).click();
  await saveResp;
  await page.reload();
  await expect(page.getByRole("combobox", { name: "优先级" })).toHaveValue(
    "P1",
  );
  // 清除
  await page.getByRole("combobox", { name: "优先级" }).click();
  await plist.getByRole("option", { name: "无" }).click();
  saveResp = page.waitForResponse(
    (r) => r.url().includes("/api/items/") && r.request().method() === "PATCH",
  );
  await page.getByRole("button", { name: "保存" }).click();
  await saveResp;
  await page.reload();
  await expect(page.getByRole("combobox", { name: "优先级" })).not.toHaveValue(
    "P1",
  );
});

test("V10 priority 设置与表格视图", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "E2E 表格 item");
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByRole("combobox", { name: "优先级" }).click();
  await page.getByRole("listbox").getByRole("option", { name: "P1" }).click();
  const saveResp = page.waitForResponse(
    (r) => r.url().includes("/api/items/") && r.request().method() === "PATCH",
  );
  await page.getByRole("button", { name: "保存" }).click();
  await saveResp;
  // 表格视图页可达且 P1 可见(优先级列默认隐藏,先开列)
  await page.goto(`/p/${projectKey}/table`);
  // YPJ-28/47:列开关已收进列配置 Popover,先开面板再点文字切换
  await page.getByText("列配置", { exact: false }).click();
  await page.getByText("优先级", { exact: true }).click();
  await expect(page.getByText("E2E 表格 item").first()).toBeVisible();
  await expect(page.getByText("P1").first()).toBeVisible();
});

test("V10 依赖——blocked 标识", async ({ page, projectKey }) => {
  const depId = await apiCreateItem(projectKey, "E2E 依赖 item");
  await apiCreateItem(projectKey, "E2E 被卡 item");
  const depNumber = (
    (await apiCall("GET", `/api/items/${depId}`)) as { number: string }
  ).number;
  await page.goto(`/p/${projectKey}/backlog`);
  // 打开被卡 item 详情,在「依赖+清单」页签内把依赖 item 设为它的前置(YPJ-11 恢复页签)
  await page.getByText("E2E 被卡 item").first().click();
  await page.getByRole("tab", { name: "依赖+清单" }).click();
  await page.getByRole("button", { name: "加依赖" }).click();
  // spec 0280(YPJ-425):原生 select → Autocomplete,走编号直达:即时命中 + 回车直加
  const pick = page.getByRole("combobox", { name: "被依赖 item" });
  await pick.fill(depNumber);
  await expect(
    page.getByText(`将添加:${depNumber} E2E 依赖 item`),
  ).toBeVisible();
  await pick.press("Enter");
  await expect(page.getByText("阻塞中").first()).toBeVisible();
});

test("回收站——删除后可恢复", async ({ page, projectKey }) => {
  await page.goto(`/p/${projectKey}/backlog`);
  await page.getByPlaceholder("新建 item").fill("E2E 回收站 item");
  await page.getByRole("button", { name: "新建 ITEM" }).click();
  await page.getByText("E2E 回收站 item").first().click();
  // 详情删除(原生 confirm 自动接受)
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "删除", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/p/${projectKey}/backlog$`)); // 从哪来回哪去(back.href)
  // 回收站列出 → 恢复 → 看板重现
  await page.goto("/recycle-bin");
  await page.getByText("E2E 回收站 item").waitFor({ timeout: 10000 });
  await page.getByRole("button", { name: "恢复" }).first().click();
  await page.goto(`/p/${projectKey}/backlog`);
  await page.getByText("E2E 回收站 item").first().waitFor({ timeout: 10000 });
});

test("看板刷新按钮可用", async ({ page, projectKey }) => {
  // 看板仅在有 active sprint 时承载(方案A):API 造板
  const itemId = await apiCreateItem(projectKey, "E2E 刷新 item", {
    estimate: true,
  });
  const sprintId = await apiCreateSprint(projectKey, "E2E 刷新 Sprint");
  await apiCall("PUT", `/api/items/${itemId}/group-membership`, {
    groupId: sprintId,
    groupType: "sprint",
  });
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprintId}/actions/start`,
    {},
  );
  await page.goto(`/p/${projectKey}`);
  await page.getByRole("button", { name: "刷新" }).click();
  await expect(
    page.getByRole("heading", { name: "To Do", exact: false }),
  ).toBeVisible();
});

test("V13-S4 详情切状态 409——补指派弹窗浮出,取消后状态不变(YPJ-280)", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "E2E 无主 item");
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByRole("combobox", { name: "item 状态" }).click();
  // D7(spec 0167):直迁终态豁免开工门禁 → 409 样本改用 START→ACTIVE(仍须有主)
  await page.getByRole("option", { name: "In Progress" }).click();
  // V4-S3 规则:开工须有主;YPJ-280:409 → 补指派弹窗而非报错条
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await expect(dialog).toContainText("请先指派负责人");
  await page.keyboard.press("Escape"); // 取消 = 无副作用
  await expect(page.getByRole("combobox", { name: "item 状态" })).toHaveValue(
    "To Do",
  );
});

test("board——根页=看板(无 active 显示补集);开始 sprint 后收窄", async ({
  page,
  projectKey,
}) => {
  const inSprint = await apiCreateItem(projectKey, "Sprint内 item", {
    estimate: true,
  });
  await apiCreateItem(projectKey, "Sprint外 item");
  const sprintId = await apiCreateSprint(projectKey, "E2E Board Sprint");
  await apiCall("PUT", `/api/items/${inSprint}/group-membership`, {
    groupId: sprintId,
    groupType: "sprint",
  });

  // 无 active:根页 = 看板(不重定向,YPJ-146),显示 backlog 补集(终态 ∪ planned 成员)
  await page.goto(`/p/${projectKey}`);
  await expect(page).toHaveURL(new RegExp(`/p/${projectKey}$`));
  await expect(page.getByText("Sprint内 item")).toBeVisible();
  await expect(page.getByText("Sprint外 item")).toHaveCount(0);

  // API 开始 sprint → 根页 = 看板,收窄为成员
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprintId}/actions/start`,
    {},
  );
  await page.goto(`/p/${projectKey}`);
  await expect(page.getByText("Sprint内 item")).toBeVisible();
  await expect(page.getByText("Sprint外 item")).toBeHidden();
});

// YPJ-277(spec 0204):assignee 过滤多选——chip 多选切换、只显选集票、刷新持久、再点取消回全部
test("277 assignee 过滤多选:chip 多选 + 刷新持久", async ({
  page,
  projectKey,
}) => {
  // 两成员三票进 active sprint:me×1、甲×1、乙×1(乙票用于断言被过滤掉)
  const sprintId = await apiCreateSprint(projectKey, "E2E 277 Sprint");
  const onboard = async (title: string, member?: string) => {
    const itemId = await apiCreateItem(projectKey, title, { estimate: true });
    if (member) {
      await apiCreateMember(member);
      const memberId = (
        await apiCall<{ memberId: string; displayName: string }[]>(
          "GET",
          "/api/members",
        )
      ).find((m) => m.displayName === member)!.memberId;
      await apiAddPoolMember(projectKey, memberId);
      await apiCall("PUT", `/api/items/${itemId}/assignee`, {
        assigneeItemId: memberId,
      });
    } else {
      await apiAssignMe(itemId);
    }
    await apiCall("PUT", `/api/items/${itemId}/group-membership`, {
      groupId: sprintId,
      groupType: "sprint",
    });
  };
  await onboard("277-me-票");
  await onboard("277-甲-票", "甲277");
  await onboard("277-乙-票", "乙277");
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprintId}/actions/start`,
    {},
  );

  await page.goto(`/p/${projectKey}`);
  const chips = page.getByTestId("filter-chips");
  await expect(page.getByText("277-me-票")).toBeVisible();
  // 多选:点 me 再点 甲277 → 只显两人文票(乙277 不显)
  await chips.getByRole("button", { name: "👤 me", exact: true }).click();
  await chips.getByRole("button", { name: "👤 甲277", exact: true }).click();
  await expect(page.getByText("277-me-票")).toBeVisible();
  await expect(page.getByText("277-甲-票")).toBeVisible();
  await expect(page.getByText("277-乙-票")).toHaveCount(0);

  // 刷新持久(localStorage JSON 数组)
  await page.reload();
  await expect(page.getByText("277-me-票")).toBeVisible();
  await expect(page.getByText("277-甲-票")).toBeVisible();
  await expect(page.getByText("277-乙-票")).toHaveCount(0);

  // 再点取消 → 选集空 = 回全部
  await chips.getByRole("button", { name: "👤 me", exact: true }).click();
  await chips.getByRole("button", { name: "👤 甲277", exact: true }).click();
  await expect(page.getByText("277-乙-票")).toBeVisible();
});
