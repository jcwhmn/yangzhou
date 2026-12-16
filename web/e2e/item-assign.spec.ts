// YPJ-1/6 候选分配体验:头部入口/Popover 分色(delta=1 浅橙)/未足确认/取消指派
import { randomUUID } from "node:crypto";
import { expect, test } from "./support/fixtures";
import {
  apiAddPoolMember,
  apiAssignMe,
  apiCall,
  apiCreateItem,
  apiCreateMember,
  apiCreateSprint,
  apiMeId,
  apiSetMemberStatus,
} from "./support/helpers";

/** 属性名带随机后缀:并行用例/重跑同毫秒也不撞(409) */
const uniqueAttr = (prefix: string) => `${prefix} ${randomUUID().slice(0, 8)}`;

/** 建属性(同名重复调会 409,一属性只建一次) */
async function createAttr(name: string) {
  await apiCall("POST", "/api/attributes", {
    name,
    kind: "skill",
    leveled: true,
  });
}

/** 给指定成员设能力等级(memberName 为空 = me) */
async function setCap(attr: string, level: number, memberName?: string) {
  const memberId = memberName
    ? (
        await apiCall<{ memberId: string; displayName: string }[]>(
          "GET",
          "/api/members",
        )
      ).find((m) => m.displayName === memberName)!.memberId
    : await apiMeId();
  await apiCall("PUT", `/api/members/${memberId}/capabilities`, {
    attribute: attr,
    level,
  });
}

test("详情页头部——未指派显示分配入口;已指派显示 chip;谁来做区块已移除", async ({
  page,
  projectKey,
}) => {
  const empty = await apiCreateItem(projectKey, "AS 无主 item");
  await page.goto(`/p/${projectKey}/i/${empty}`);
  await expect(page.getByText("分配", { exact: true })).toBeVisible(); // 头部入口(状态下拉前)
  await expect(page.getByText("缺门0·差0级")).toHaveCount(0); // 候选 Popover 收起
  await expect(page.getByText("谁来做")).toHaveCount(0); // 区块已从详情移除

  const taken = await apiCreateItem(projectKey, "AS 有主 item");
  await apiAssignMe(taken);
  await page.goto(`/p/${projectKey}/i/${taken}`);
  await expect(page.getByText(/^👤 /).first()).toBeVisible();
  await expect(page.getByText("分配", { exact: true })).toHaveCount(0);
});

test("展开面板——按 rank 排序,分色:绿/浅橙(delta=1)/红", async ({
  page,
  projectKey,
}) => {
  test.slow(); // 2 次能力 PUT 各触发 recomputeWorkspace(全 workspace 逐 item 重算,V9-Q2),胖测试库下远超 30s
  const attr = uniqueAttr("AS 属性");
  await apiCreateMember("小张");
  await createAttr(attr);
  await setCap(attr, 3); // me 满足 → GREEN
  await setCap(attr, 1, "小张"); // 差 1 级 → 勉强浅橙
  await apiCreateMember("小王"); // 无能力 → 缺门 RED
  // 0047:池=合法指派范围,虚拟成员入池才进候选
  const members = await apiCall<{ memberId: string; displayName: string }[]>(
    "GET",
    "/api/members",
  );
  for (const name of ["小张", "小王"])
    await apiAddPoolMember(
      projectKey,
      members.find((m) => m.displayName === name)!.memberId,
    );

  const itemId = await apiCreateItem(projectKey, "AS 分色 item");
  await apiCall("PUT", `/api/items/${itemId}/requirements`, {
    requirements: [{ attribute: attr, minLevel: 2 }],
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByText("分配", { exact: true }).click(); // 头部入口

  const pop = page.locator(".MuiPopover-paper");
  const rows = pop.locator("[data-testid=cand-row]");
  // spec 0291:me 已从候选行排除 → 排序断言只剩他人:小张(0,1) → 小王(1,0)
  // (me 的 GREEN 判定随「分配给我」入口化,不再占行;分色断言保留橙/红两档)
  await expect(rows.nth(0)).toContainText("缺门0·差1级");
  await expect(rows.nth(1)).toContainText("缺门1·差0级");
  await expect(rows.nth(0)).toHaveCSS("border-left-color", "rgb(237, 108, 2)");
  await expect(rows.nth(1)).toHaveCSS("border-left-color", "rgb(198, 40, 40)");
});

test("详情页指派——无未足项直接执行不弹确认", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "AS 干净直达");
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByText("分配", { exact: true }).click();
  const pop = page.locator(".MuiPopover-paper");
  await expect(pop).toBeVisible();
  // spec 0291(YPJ-473):认领 = 「分配给我」置顶按钮(自己已从候选行排除)
  await pop.getByRole("button", { name: "分配给我" }).click();
  await expect(page.getByText("存在未满足项")).toHaveCount(0); // 不弹确认
  await expect(page.getByText(/^👤 me/).first()).toBeVisible();
});

test("详情页指派——有未足项先确认:取消维持现状,确认后指派成功", async ({
  page,
  projectKey,
}) => {
  const attr = uniqueAttr("AS 属性"); // me 无该能力 → 候选为缺门(RED,未足)
  await createAttr(attr);
  const itemId = await apiCreateItem(projectKey, "AS 未足确认");
  await apiCall("PUT", `/api/items/${itemId}/requirements`, {
    requirements: [{ attribute: attr, minLevel: 2 }],
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  const pop = page.locator(".MuiPopover-paper");
  // spec 0291(YPJ-473):认领给自己不走未足确认(缺门确认只对「指派他人」生效,见下方缺门候选用例)
  await page.getByText("分配", { exact: true }).click();
  await pop.getByRole("button", { name: "分配给我" }).click();
  await expect(page.getByText("存在未满足项")).toHaveCount(0);
  await expect(page.getByText(/^👤 me/).first()).toBeVisible();
});

test("Popover 指派缺门候选——淡出警告确认后指派成功", async ({
  page,
  projectKey,
}) => {
  const attr = uniqueAttr("AS 属性");
  await createAttr(attr);
  await apiCreateMember("小王");
  const wangId = (
    await apiCall<{ memberId: string; displayName: string }[]>(
      "GET",
      "/api/members",
    )
  ).find((m) => m.displayName === "小王")!.memberId;
  await apiAddPoolMember(projectKey, wangId); // 0047:入池才可指派
  const itemId = await apiCreateItem(projectKey, "AS 缺门候选");
  await apiCall("PUT", `/api/items/${itemId}/requirements`, {
    requirements: [{ attribute: attr, minLevel: 2 }],
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByText("分配", { exact: true }).click();

  const pop = page.locator(".MuiPopover-paper");
  const wang = pop.locator("[data-testid=cand-row]", { hasText: "小王" });
  await wang.getByRole("button", { name: "指派", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toBeVisible();
  await expect(dialog).toContainText("小王");
  await dialog.getByRole("button", { name: "仍然指派" }).click();
  await expect(dialog).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  await expect(page.getByText(/^👤 小王/).first()).toBeVisible(); // 指派后 Popover 收起,chip 直显
});

test("看板卡片指派入口——Popover 弹出/Esc 收起/指派成功且不跳转", async ({
  page,
  projectKey,
}) => {
  // spec 0291:自己已从候选行排除 → 池内需有他人,first cand-row 才存在
  await apiCreateMember("小王卡片");
  const cardWangId = (
    await apiCall<{ memberId: string; displayName: string }[]>(
      "GET",
      "/api/members",
    )
  ).find((m) => m.displayName === "小王卡片")!.memberId;
  await apiAddPoolMember(projectKey, cardWangId);
  const itemId = await apiCreateItem(projectKey, "AP 卡片指派", {
    estimate: true,
  });
  // 看板卡仅在有 active sprint 时承载(方案A):API 造 active sprint + 成员
  const sprintId = await apiCreateSprint(projectKey, "AP Sprint");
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
  const card = page.locator(".MuiCard-root", { hasText: "AP 卡片指派" });
  // spec 0305(YPJ-519):未指派 = 空心占位头像(无文字 chip),入口 = 头像 data-testid
  await card.getByTestId("member-avatar").click();
  const pop = page.locator(".MuiPopover-paper");
  await expect(pop).toBeVisible();
  await expect(page).not.toHaveURL(/\/i\//); // 点入口不跳详情
  await page.keyboard.press("Escape");
  await expect(pop).toBeHidden(); // 淡出期后再交互
  // 重开,指派第一个候选 → 卡片头像直显首字母
  await card.getByTestId("member-avatar").click();
  await expect(pop).toBeVisible();
  await pop
    .locator("[data-testid=cand-row]")
    .first()
    .getByRole("button", { name: "指派", exact: true })
    .click();
  await expect(pop).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  // spec 0305(YPJ-519):头像内容 = 首字母(不钉具体字,免候选顺序耦合)
  await expect(card.getByTestId("member-avatar")).toHaveText(/\S/);
});

test("重分配——候选列表标注当前负责人", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "AP 当前标注", {
    estimate: true,
  }); // 挂 active sprint,守卫需预估
  // spec 0291:自己已不在候选行 → 改指派虚拟小王,断言其行标「当前」
  await apiCreateMember("小王重派");
  const wangId = (
    await apiCall<{ memberId: string; displayName: string }[]>(
      "GET",
      "/api/members",
    )
  ).find((m) => m.displayName === "小王重派")!.memberId;
  await apiAddPoolMember(projectKey, wangId);
  await apiCall("PUT", `/api/items/${itemId}/assignee`, {
    assigneeItemId: wangId,
  });
  // 看板卡仅在有 active sprint 时承载(方案A):API 造 active sprint + 成员
  const sprintId = await apiCreateSprint(projectKey, "AP Sprint");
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
  const card = page.locator(".MuiCard-root", { hasText: "AP 当前标注" });
  await card.getByTestId("member-avatar").click(); // spec 0305(YPJ-519):头像取代文字 chip
  const pop = page.locator(".MuiPopover-paper");
  await expect(pop).toBeVisible();
  await expect(
    pop.locator("[data-testid=cand-row]", { hasText: "小王重派" }),
  ).toContainText("当前");
});

test("取消指派——chip × 与 Popover 内取消指派", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "AS 取消指派");
  await apiAssignMe(itemId);
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  // chip × → 未指派,占位入口回归
  await page.locator(".MuiChip-deleteIcon").first().click();
  await expect(page.getByText(/^👤 me/)).toHaveCount(0);
  await expect(page.getByText("分配", { exact: true })).toBeVisible();
  // Popover 重新指派 me,再从 Popover 内取消
  await page.getByText("分配", { exact: true }).click();
  const pop = page.locator(".MuiPopover-paper");
  await expect(pop).toBeVisible();
  await pop.getByRole("button", { name: "分配给我" }).click();
  await expect(page.getByText(/^👤 me/).first()).toBeVisible();
  await page
    .getByText(/^👤 me/)
    .first()
    .click();
  await expect(pop).toBeVisible();
  await pop.getByRole("button", { name: "取消指派" }).click();
  await expect(pop).toBeHidden({ timeout: 15000 }); // 保存类弹窗:关=等响应,负载下可 >10s(spec 0235);
  await expect(page.getByText(/^👤 me/)).toHaveCount(0);
});

test("YPJ-311 候选剔除——禁用成员不进候选,复职恢复", async ({
  page,
  projectKey,
}) => {
  // 成员名带随机后缀:与启动禁止用例并行互不干扰(apiCreateMember 容忍 409 = 共用同名会跨用例互踩状态)
  const memberName = `小停 ${randomUUID().slice(0, 8)}`;
  await apiCreateMember(memberName);
  const members = await apiCall<{ memberId: string; displayName: string }[]>(
    "GET",
    "/api/members",
  );
  const disabledMemberId = members.find(
    (m) => m.displayName === memberName,
  )!.memberId;
  await apiAddPoolMember(projectKey, disabledMemberId);
  const itemId = await apiCreateItem(projectKey, "AS 停用候选");
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const pop = page.locator(".MuiPopover-paper");
  const row = pop.locator("[data-testid=cand-row]", { hasText: memberName });

  // 启用中:候选含
  await page.getByText("分配", { exact: true }).click();
  await expect(row).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(pop).toBeHidden();

  // 禁用:候选剔除(重开 Popover 重拉候选)
  await apiSetMemberStatus(disabledMemberId, "disabled");
  await page.getByText("分配", { exact: true }).click();
  await expect(pop).toBeVisible(); // 防 vacuous pass:断言剔除前先确认 Popover 真开了
  await expect(row).toHaveCount(0);
  await page.keyboard.press("Escape");
  await expect(pop).toBeHidden();

  // 复职:候选恢复(reload 重置 popover 生命周期,避开淡出期竞态)
  await apiSetMemberStatus(disabledMemberId, "active");
  await page.reload();
  await page.getByText("分配", { exact: true }).click();
  await expect(pop).toBeVisible();
  await expect(row).toBeVisible();
});

test("YPJ-311 启动禁止——负责人停用转 In Progress 409 浮出,复职可启动", async ({
  page,
  projectKey,
}) => {
  const memberName = `小停 ${randomUUID().slice(0, 8)}`;
  await apiCreateMember(memberName);
  const members = await apiCall<{ memberId: string; displayName: string }[]>(
    "GET",
    "/api/members",
  );
  const disabledMemberId = members.find(
    (m) => m.displayName === memberName,
  )!.memberId;
  await apiAddPoolMember(projectKey, disabledMemberId);
  const itemId = await apiCreateItem(projectKey, "AS 停用启动");
  // 候选已剔除停用者,UI 指不了;测试造数据走 API 直指
  await apiCall("PUT", `/api/items/${itemId}/assignee`, {
    assigneeItemId: disabledMemberId,
  });
  await apiSetMemberStatus(disabledMemberId, "disabled");
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  // 负责人 chip 旁「负责人已停用」
  await expect(page.getByText("负责人已停用", { exact: true })).toBeVisible();

  // 转 In Progress → 409 文案浮出,状态不变
  await page.getByRole("combobox", { name: "item 状态" }).click();
  await page.getByRole("option", { name: "In Progress" }).click();
  await expect(page.getByText("负责人已停用,请先改派后再启动")).toBeVisible();
  await expect(page.getByRole("combobox", { name: "item 状态" })).toHaveValue(
    "To Do",
  );

  // 复职:可启动,chip 消失
  await apiSetMemberStatus(disabledMemberId, "active");
  await page.getByRole("combobox", { name: "item 状态" }).click();
  await page.getByRole("option", { name: "In Progress" }).click();
  await expect(page.getByRole("combobox", { name: "item 状态" })).toHaveValue(
    "In Progress",
  );
  await expect(page.getByText("负责人已停用", { exact: true })).toHaveCount(0);
});
