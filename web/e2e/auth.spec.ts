// 登录/会话/上次项目——本文件走 UI 登录(登录行为本身是被测对象)
import { expect, test } from "@playwright/test";
import { config } from "./config";
import {
  apiCall,
  apiCreateAccount,
  apiCreateProject,
  apiDeleteAccount,
  apiProjectId,
  assertNotKicked,
  injectToken,
  apiToken,
  patchContext,
  uiLoginAs,
  uniqueKey,
} from "./support/helpers";

// spec 0272(YPJ-401):导航后等根壳水合完成;本文件不用 support/fixtures,故显式接一次
//(用例自建的额外 context 各自新起,需在 newContext 后补 patchContext)
test.beforeEach(({ page }) => patchContext(page.context()));

async function uiLogin(page: import("@playwright/test").Page) {
  await page.goto("/login");
  await page.getByLabel("用户名").fill(config.username);
  await page.getByLabel("密码").fill(config.password);
  await page.getByRole("button", { name: "登录" }).click();
}

test.describe.configure({ mode: "serial" });

test("登录进首页 @smoke", async ({ page }) => {
  await page.goto("/login");
  await page.getByLabel("用户名").fill(config.username);
  await page.getByLabel("密码").fill(config.password);
  await page.getByRole("button", { name: "登录" }).click();
  // 登录后落在首页或上次项目(V11-S1),两者都算成功
  await expect(page).toHaveURL(/\/$|\/p\/[A-Z0-9]+$/);
  assertNotKicked(page); // spec 0243:登录成功却落 /login = 会话被踢
});

test("V11-S1 登录后进入上次项目", async ({ page }) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const token = await apiToken();
  // 看板 mount 写 last-project;API 再兜底写一次,压掉并行用例的干扰写
  await page.goto(`/p/${key}`);
  // 未登录看板会被 client 端重定向回 /login;等它落定,否则与 uiLogin 的 goto 同 URL 双导航互掐(prod 首载竞态,2026-10-10 CI 取证)
  await expect(page).toHaveURL(/\/login$/);
  await fetch(`${config.apiURL}/api/members/me/last-project`, {
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify({ key }),
  });
  // 清会话重新登录 → 落回该项目(board 页偶发 client 重定向会打断 evaluate,改用 init script 删 token)
  await page.addInitScript(() => localStorage.removeItem("yz-token"));
  await uiLogin(page);
  await expect(page).toHaveURL(new RegExp(`/p/${key}$`));
  assertNotKicked(page); // spec 0243
});

test("V13-S2 退出登录 + 悬空 last-project 回首页", async ({ page }) => {
  const token = await apiToken();
  // last-project 指向不存在的项目(模拟项目被删/并行写覆盖)
  await fetch(`${config.apiURL}/api/members/me/last-project`, {
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify({ key: "GONE99" }),
  });
  await uiLogin(page);
  // V13-S2(b):悬空 key 校验 404 → 停留首页
  await expect(page).toHaveURL(/\/$/);
  await expect(
    page.getByRole("heading", { name: "项目", exact: true }),
  ).toBeVisible();
  // 退出登录:token 清掉,回 /login(YPJ-304 起在「账号 ▾」菜单内)
  await page.getByRole("button", { name: "账号" }).click();
  await page.getByRole("menuitem", { name: "退出登录" }).click();
  await expect(page).toHaveURL(/\/login$/);
  expect(
    await page.evaluate(() => localStorage.getItem("yz-token")),
  ).toBeNull();
});

test("spec 0183 E1 新号无 last-project 登录落 home(所挂项目可见)", async ({
  page,
}) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const username = `pw${Date.now()}`;
  const memberId = await apiCreateAccount(username, "secret123", [
    await apiProjectId(key),
  ]);
  try {
    await uiLoginAs(page, username, "secret123");
    // whoami lastProjectKey 为空 → 不直达,落 home;C8 所挂项目可见
    await expect(page).toHaveURL(/\/$/);
    assertNotKicked(page); // spec 0243
    await expect(page.locator(`a[href="/p/${key}"]`)).toBeVisible();
  } finally {
    await apiDeleteAccount(memberId).catch(() => {});
  }
});

test("spec 0183 E2 改密成功被踢回登录页(绿提示),旧密失效、新密可重登", async ({
  page,
}) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const username = `pw${Date.now()}`;
  const memberId = await apiCreateAccount(username, "secret123", [
    await apiProjectId(key),
  ]);
  try {
    await uiLoginAs(page, username, "secret123");
    await expect(page).toHaveURL(/\/$/);
    await page.getByRole("button", { name: "账号" }).click();
    await page.getByRole("menuitem", { name: "修改密码" }).click();
    const dialog = page.getByRole("dialog", { name: "修改密码" });
    await dialog.getByLabel("旧密码").fill("secret123");
    await dialog.getByLabel("新密码", { exact: true }).fill("newpass456");
    await dialog.getByLabel("确认新密码").fill("newpass456");
    await dialog.getByRole("button", { name: "确认修改" }).click();
    await expect(page).toHaveURL(/\/login\?reason=password-changed$/);
    await expect(
      page.getByText("密码已修改,请使用新密码重新登录"),
    ).toBeVisible();
    // 旧密失效(改密 + 全会话 blacklist)
    const oldLogin = await fetch(`${config.apiURL}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password: "secret123" }),
    });
    expect(oldLogin.status).toBe(401);
    // 方案 A fail-closed(spec 0244):与踢出同秒重登的新 token 会被误拒 → 落 / 后即被踢回 /login;
    // 越秒后再登,新 token 必活(iat > 踢出秒)
    await page.waitForTimeout(1100);
    // 新密重登
    await uiLoginAs(page, username, "newpass456");
    await expect(page).toHaveURL(/\/$/);
  } finally {
    await apiDeleteAccount(memberId).catch(() => {});
  }
});

test("spec 0184 N1 纯池成员不见 admin 入口;直访 /members 见 403 块(URL 不变)", async ({
  page,
}) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const username = `az${Date.now()}`;
  const memberId = await apiCreateAccount(username, "secret123", [
    await apiProjectId(key),
  ]);
  try {
    await uiLoginAs(page, username, "secret123");
    await expect(page).toHaveURL(/\/$/);
    // 导航门:admin-only 入口不渲染,其余照旧
    await expect(
      page.getByRole("link", { name: "成员", exact: true }),
    ).toHaveCount(0);
    await expect(
      page.getByRole("link", { name: "词表", exact: true }),
    ).toHaveCount(0);
    await expect(
      page.getByRole("link", { name: "我的能力", exact: true }),
    ).toBeVisible();
    // 页级守卫:按 me.admin 判,内联 403 块,不跳页
    await page.goto("/members");
    await expect(page.getByText("无权访问该页面。")).toBeVisible();
    await expect(page).toHaveURL(/\/members$/);
  } finally {
    await apiDeleteAccount(memberId).catch(() => {});
  }
});

test("spec 0184 N2 admin 入口齐;/members 照常", async ({ page }) => {
  await injectToken(page);
  await page.goto("/");
  await expect(
    page.getByRole("link", { name: "成员", exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("link", { name: "词表", exact: true }),
  ).toBeVisible();
  await page.goto("/members");
  await expect(
    page.getByRole("heading", { name: "成员管理", exact: true }),
  ).toBeVisible();
});

test("spec 0185 N3 UI 建号→新号仅见所挂项目;同用户名再建 409 透传框内", async ({
  page,
}) => {
  const keyA = uniqueKey();
  const keyB = uniqueKey();
  await apiCreateProject(keyA);
  await apiCreateProject(keyB);
  const username = `ac${Date.now()}`;
  const optA = `E2E ${keyA} (${keyA})`; // MenuItem 文本 = renderValue 文本
  await injectToken(page); // admin 冷启动
  await page.goto("/members");
  await expect(
    page.getByRole("heading", { name: "成员管理", exact: true }),
  ).toBeVisible();
  // 前端镜像规则:未勾项目时「创建」禁用
  await page.getByRole("button", { name: "新建账号", exact: true }).click();
  const dlg = page.getByRole("dialog");
  // MUI required 的星号 aria-hidden:可访问名 = 「显示名」,但 label 文本是「显示名 *」→ getByLabel exact 对不上,按 role+name 定位
  const field = (name: string) =>
    dlg.getByRole("textbox", { name, exact: true });
  // 多选不走 selectOption:其回读按 combobox 可访问名找元素,而 MUI 7 的名字状态相关(空=标签 / 有值=标签+选中值 / 打开=空),会反复点选项翻转选中态;框内唯一 combobox 不按名字定位
  const pickProject = async (opt: string) => {
    const combo = dlg.getByRole("combobox");
    await combo.click();
    await page.getByRole("option", { name: opt }).click();
    // Escape 只关栈顶 modal(菜单,MUI useModal isTopModal + stopPropagation),Dialog 不受影响
    await page.keyboard.press("Escape");
    await expect(combo).toHaveText(opt);
  };
  await field("显示名").fill(username);
  await field("用户名").fill(username);
  await field("密码").fill("secret123");
  await expect(
    dlg.getByRole("button", { name: "创建", exact: true }),
  ).toBeDisabled();
  await pickProject(optA);
  await dlg.getByRole("button", { name: "创建", exact: true }).click();
  await expect(dlg).toHaveCount(0);
  const row = page.getByRole("row").filter({ hasText: username });
  await expect(row).toBeVisible();
  // 目录三列:admin — / 启用 / 项目数 1(列序:成员, admin, 状态, 项目数)
  // spec 0194:admin 格是未勾 checkbox(旧行内文字「—」已废);新号未授 admin
  await expect(
    row.getByRole("checkbox", { name: `admin:${username}`, exact: true }),
  ).not.toBeChecked();
  // spec 0194:目录列断言改行内控件(admin 未勾 checkbox / 状态 Switch checked);项目数仍文本
  const statusSw = row.getByRole("switch", {
    name: `状态:${username}`,
    exact: true,
  });
  await expect(statusSw).toBeChecked();
  await expect(row.getByRole("cell").nth(3)).toHaveText("1");
  // YPJ-312:项目数格 tooltip 列「name (KEY)」
  await row.getByRole("cell").nth(3).hover();
  await expect(page.getByRole("tooltip")).toHaveText(optA);
  await page.mouse.move(0, 0);

  // 409 透传:同 username(displayName 换个以避开重名 409)→ 框内红字、框不关、表单保留
  await page.getByRole("button", { name: "新建账号", exact: true }).click();
  await field("显示名").fill(`${username}2`);
  await field("用户名").fill(username);
  await field("密码").fill("secret123");
  await pickProject(optA);
  await dlg.getByRole("button", { name: "创建", exact: true }).click();
  await expect(dlg.getByText(`用户名已被占用:${username}`)).toBeVisible();
  await expect(field("用户名")).toHaveValue(username);
  await dlg.getByRole("button", { name: "取消", exact: true }).click();
  await expect(dlg).toHaveCount(0);

  // M-166-1:新号登录落 home,仅见所挂项目 A,不见 B(新页避开 injectToken 的 admin init script)
  const p2 = await page.context().newPage();
  try {
    await uiLoginAs(p2, username, "secret123");
    await expect(p2).toHaveURL(/\/$/);
    await expect(p2.locator(`a[href="/p/${keyA}"]`)).toBeVisible();
    await expect(p2.locator(`a[href="/p/${keyB}"]`)).toHaveCount(0);
  } finally {
    await p2.close();
    const members = await apiCall<
      { memberId: string; username: string | null }[]
    >("GET", "/api/members");
    const me = members.find((m) => m.username === username);
    if (me) await apiDeleteAccount(me.memberId).catch(() => {});
  }
});

// ---- YPJ-307(spec 0186)治理流程;YPJ-315(spec 0194)改行内控件:aria-label = `<列名>:<displayName>` ----

test("spec 0194 N4 治理三连(行内图标/Switch):UI 重置密码→对方会话 401、旧密拒/新密登;禁用→登录统一文案(YPJ-450);复职→可登;删号", async ({
  page,
  browser,
}) => {
  const keyA = uniqueKey();
  await apiCreateProject(keyA);
  const username = `gv${Date.now()}`;
  const memberId = await apiCreateAccount(username, "secret123", [
    await apiProjectId(keyA),
  ]);
  const ctx2 = await browser.newContext();
  patchContext(ctx2);
  const p2 = await ctx2.newPage();
  const row = page.getByRole("row").filter({ hasText: username });
  const resetBtn = () =>
    row.getByRole("button", { name: `重置密码:${username}`, exact: true });
  const statusSw = () =>
    row.getByRole("switch", { name: `状态:${username}`, exact: true });
  const deleteBtn = () =>
    row.getByRole("button", { name: `删号:${username}`, exact: true });
  try {
    await uiLoginAs(p2, username, "secret123");
    await expect(p2).toHaveURL(/\/$/);
    await injectToken(page);
    await page.goto("/members");
    await expect(row).toBeVisible();
    await expect(row.getByText("无任何项目,考虑禁用")).toHaveCount(0);

    // 重置密码:前端镜像 ≥8
    await resetBtn().click();
    let dlg = page.getByRole("dialog");
    const pw = dlg.getByRole("textbox", { name: "新密码", exact: true });
    await pw.fill("short12");
    await expect(
      dlg.getByRole("button", { name: "重置", exact: true }),
    ).toBeDisabled();
    await pw.fill("newpass123");
    await dlg.getByRole("button", { name: "重置", exact: true }).click();
    await expect(dlg).toHaveCount(0);
    // 黑名单:对方会话即刻 401 → /login;旧密被拒、新密可登
    await p2.reload();
    await expect(p2).toHaveURL(/\/login/);
    await uiLoginAs(p2, username, "secret123");
    await expect(p2).toHaveURL(/\/login/);
    // 方案 A fail-closed(spec 0244):与踢出同秒重登的新 token 会被误拒;越秒后再登新 token 必活
    await p2.waitForTimeout(1100);
    await uiLoginAs(p2, username, "newpass123");
    await expect(p2).toHaveURL(/\/$/);

    // 禁用:Switch → 确认框 → 对方会话 401 + 登录统一文案「用户名或密码错误」(YPJ-450:不泄露状态,后端原文透传);受控 Switch 不回弹,重拉后 unchecked
    await statusSw().click();
    dlg = page.getByRole("dialog");
    await dlg.getByRole("button", { name: "禁用", exact: true }).click();
    await expect(dlg).toHaveCount(0);
    await expect(statusSw()).not.toBeChecked();
    await p2.reload();
    await expect(p2).toHaveURL(/\/login/);
    await uiLoginAs(p2, username, "newpass123");
    await expect(p2.getByText("用户名或密码错误")).toBeVisible();
    await expect(p2).toHaveURL(/\/login/);

    // 复职 → 可登
    await statusSw().click();
    dlg = page.getByRole("dialog");
    await dlg.getByRole("button", { name: "复职", exact: true }).click();
    await expect(dlg).toHaveCount(0);
    await expect(statusSw()).toBeChecked();
    await uiLoginAs(p2, username, "newpass123");
    await expect(p2).toHaveURL(/\/$/);

    // 删号:图标 → 确认 → 行消失
    await deleteBtn().click();
    dlg = page.getByRole("dialog");
    await dlg.getByRole("button", { name: "删号", exact: true }).click();
    await expect(dlg).toHaveCount(0);
    await expect(row).toHaveCount(0);
  } finally {
    await ctx2.close();
    await apiDeleteAccount(memberId).catch(() => {});
  }
});

test("spec 0194 N5 停用候选提示;勾 admin→对方硬刷新 nav 出现「成员」;收→消失;自己行 Switch disabled、无自伤图标→收自己 admin「最后 admin 不可收」页级红字", async ({
  page,
  browser,
}) => {
  // 前置:测试库 workspace admin 唯一(bootstrap),否则「最后 admin」段不成立
  const adminsOf = async () =>
    (await apiCall<{ admin: boolean }[]>("GET", "/api/members")).filter(
      (m) => m.admin,
    );
  expect(await adminsOf()).toHaveLength(1);
  const keyA = uniqueKey();
  await apiCreateProject(keyA);
  const username = `ad${Date.now()}`;
  const memberId = await apiCreateAccount(username, "secret123", [
    await apiProjectId(keyA),
  ]);
  // 出池 → projectIds 空 → 停用候选(C8)
  await apiCall("DELETE", `/api/projects/${keyA}/members/${memberId}`);
  const ctx2 = await browser.newContext();
  patchContext(ctx2);
  const p2 = await ctx2.newPage();
  const row = page.getByRole("row").filter({ hasText: username });
  try {
    await uiLoginAs(p2, username, "secret123");
    await expect(p2).toHaveURL(/\/$/);
    const navMembers = p2.getByRole("link", { name: "成员", exact: true });
    await expect(navMembers).toHaveCount(0);
    await injectToken(page);
    await page.goto("/members");
    await expect(row).toBeVisible();
    await expect(row.getByText("无任何项目,考虑禁用")).toBeVisible();
    // A86 根因(3/3 强制):AppNav 是 next/dynamic ssr:false(YPJ-52),晚挂载把整页下推一个导航栏高,
    // 行脱离静止光标 → mouseleave 清掉 MUI enterTimer,tooltip 永不挂载(CI 慢才现,本地快从不复现)。
    // 先等「成员」导航链(= me.admin 门 → 导航栏已挂载 → 布局已定型)再 hover。
    await expect(
      page.getByRole("link", { name: "成员", exact: true }),
    ).toBeVisible();
    // YPJ-312:0 项目 → tooltip「(无项目)」
    await row.getByRole("cell").nth(3).hover();
    await expect(page.getByRole("tooltip")).toHaveText("(无项目)");
    await page.mouse.move(0, 0);

    // 勾 admin → checkbox checked;对方硬刷新后 nav 出现(me-store 不推送,0184 接受项)
    const adminCk = () =>
      row.getByRole("checkbox", { name: `admin:${username}`, exact: true });
    // 受控 checkbox:check() 会验证点击即翻转(但翻转要等 PUT+重拉)→ 用 click() 单击一次,断言自等重拉
    await adminCk().click();
    await expect(adminCk()).toBeChecked();
    await p2.reload();
    await expect(navMembers).toBeVisible();

    // 收 admin → unchecked
    await adminCk().click();
    await expect(adminCk()).not.toBeChecked();
    await p2.reload();
    await expect(navMembers).toHaveCount(0);

    // 自己行:无自伤图标、Switch disabled;收自己 admin → 409 原文落页级,勾回弹、admin 仍唯一
    const me = await apiCall<{ displayName: string }>("GET", "/api/members/me");
    const myRow = page.getByRole("row").filter({ hasText: me.displayName });
    await expect(
      myRow.getByRole("button", {
        name: `重置密码:${me.displayName}`,
        exact: true,
      }),
    ).toHaveCount(0);
    await expect(
      myRow.getByRole("button", {
        name: `删号:${me.displayName}`,
        exact: true,
      }),
    ).toHaveCount(0);
    const mySw = myRow.getByRole("switch", {
      name: `状态:${me.displayName}`,
      exact: true,
    });
    await expect(mySw).toBeDisabled();
    const myAdmin = myRow.getByRole("checkbox", {
      name: `admin:${me.displayName}`,
      exact: true,
    });
    await expect(myAdmin).toBeChecked();
    await myAdmin.click();
    await expect(page.getByText("最后 admin 不可收")).toBeVisible();
    await expect(myAdmin).toBeChecked();
    expect(await adminsOf()).toHaveLength(1);
  } finally {
    await ctx2.close();
    await apiDeleteAccount(memberId).catch(() => {});
  }
});

test("spec 0189 N6 面板授 lead→对方见⚙且可建 milestone;member(池基础)入口常驻(YPJ-326 修订1)无管理权由服务端把守", async ({
  page,
  browser,
}) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const pid = await apiProjectId(key);
  const alice = `ed${Date.now()}`;
  const bob = `vw${Date.now()}`;
  const aliceId = await apiCreateAccount(alice, "secret123", [pid]);
  const bobId = await apiCreateAccount(bob, "secret123", [pid]);
  const ctxA = await browser.newContext();
  const ctxB = await browser.newContext();
  patchContext(ctxA);
  patchContext(ctxB);
  try {
    // bob 保持池基础 member(YPJ-314:viewer 已并入 member,无需授行);alice 走 UI 授 lead
    await injectToken(page);
    await page.goto(`/p/${key}`);
    await page.getByRole("button", { name: "项目设置", exact: true }).click();
    const dlg = page.getByRole("dialog");
    await dlg.getByText("项目成员池", { exact: true }).click();
    // 面板是 Stack 不是表格:取「含该名且含『移除』」的最深 Stack 即该行(移除恒在,授权后按钮集会变)
    const rowOf = (name: string) =>
      dlg
        .locator(".MuiStack-root")
        .filter({ hasText: name })
        .filter({
          has: page.getByRole("button", { name: "移除", exact: true }),
        })
        .last();
    const aliceRow = rowOf(alice);
    await aliceRow
      .getByRole("button", { name: "授 lead", exact: true })
      .click();
    await expect(aliceRow.getByText("lead", { exact: true })).toBeVisible();
    await expect(aliceRow.getByText("member", { exact: true })).toHaveCount(0);
    const bobRow = rowOf(bob);
    await expect(bobRow.getByText("member", { exact: true })).toBeVisible();

    // alice:⚙ 可见;接口级佐证可建 milestone
    const pa = await ctxA.newPage();
    await uiLoginAs(pa, alice, "secret123");
    await expect(pa).toHaveURL(/\/$/); // 等登录落地再导航(否则撞上登录中的跳转被送回 /login)
    await pa.goto(`/p/${key}`);
    await expect(
      pa.getByRole("button", { name: "项目设置", exact: true }),
    ).toBeVisible();
    const loginRes = await fetch(`${config.apiURL}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: alice, password: "secret123" }),
    });
    const aliceToken = ((await loginRes.json()) as { token: string }).token;
    const ms = await fetch(`${config.apiURL}/api/projects/${key}/milestones`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${aliceToken}`,
      },
      body: JSON.stringify({ name: "lead 建的站", targetDate: "2027-06-01" }),
    });
    expect(ms.status).toBe(201);

    // bob(member):⚙ 常驻(YPJ-326 修订1 用户拍板:入口不再按权限隐藏);
    // 管理权差异由服务端把守,此处只验入口存在
    const pb = await ctxB.newPage();
    await uiLoginAs(pb, bob, "secret123");
    await expect(pb).toHaveURL(/\/$/);
    await pb.goto(`/p/${key}`);
    await expect(
      pb.getByRole("button", { name: "项目设置", exact: true }),
    ).toBeVisible();
  } finally {
    await ctxA.close();
    await ctxB.close();
    await apiDeleteAccount(aliceId).catch(() => {});
    await apiDeleteAccount(bobId).catch(() => {});
  }
});

test("spec 0190 N7 项目内建号(☑/不勾 两态 whoami;409 透传)+ 池内重置→旧密 401 + 游客:直访 403 页 / 列表空态无创建表单", async ({
  page,
  browser,
}) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const pid = await apiProjectId(key);
  const stamp = Date.now();
  const ed = `ped${stamp}`;
  const pool = `ppo${stamp}`;
  const guest = `pgt${stamp}`;
  // C8:建号必挂 ≥1 项目;游客 = 建号后出池
  const guestId = await apiCreateAccount(guest, "secret123", [pid]);
  await apiCall("DELETE", `/api/projects/${key}/members/${guestId}`);
  const login = async (u: string, pw: string) => {
    const r = await fetch(`${config.apiURL}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: u, password: pw }),
    });
    const body = (await r.json()) as { token?: string };
    return { status: r.status, token: body.token };
  };
  const ctx = await browser.newContext(); // 游客专用(见尾段注释)
  patchContext(ctx);
  try {
    await injectToken(page);
    await page.goto(`/p/${key}`);
    await page.getByRole("button", { name: "项目设置", exact: true }).click();
    const hub = page.getByRole("dialog");
    await hub.getByText("项目成员池", { exact: true }).click();

    // ☑授予 lead → 201;whoami 含该项目 lead(grantEditor 字段名沿用历史名,YPJ-314)
    const openAcct = async () => {
      await hub
        .getByRole("button", { name: "项目内建号", exact: true })
        .click();
      // 设置中枢也是 dialog:按标题定位,关框后 toHaveCount(0) 才成立
      const dlg = page
        .getByRole("dialog")
        .filter({ hasText: "项目内建登录账号" });
      await expect(
        dlg.getByRole("textbox", { name: "显示名", exact: true }),
      ).toBeVisible();
      return dlg;
    };
    let dlg = await openAcct();
    await dlg.getByRole("textbox", { name: "显示名", exact: true }).fill(ed);
    await dlg.getByRole("textbox", { name: "用户名", exact: true }).fill(ed);
    await dlg
      .getByRole("textbox", { name: "密码", exact: true })
      .fill("secret123");
    await dlg.getByRole("checkbox").check();
    await dlg.getByRole("button", { name: "创建", exact: true }).click();
    await expect(dlg).toHaveCount(0);
    await expect(hub.getByText(ed, { exact: true })).toBeVisible();
    const edTok = (await login(ed, "secret123")).token!;
    const edMe = (await (
      await fetch(`${config.apiURL}/api/members/me`, {
        headers: { Authorization: `Bearer ${edTok}` },
      })
    ).json()) as { projectRoles: { projectId: string; role: string }[] };
    expect(edMe.projectRoles).toEqual([{ projectId: pid, role: "lead" }]);

    // 不勾 → 仅池(whoami 无角色行)
    dlg = await openAcct();
    await dlg.getByRole("textbox", { name: "显示名", exact: true }).fill(pool);
    await dlg.getByRole("textbox", { name: "用户名", exact: true }).fill(pool);
    await dlg
      .getByRole("textbox", { name: "密码", exact: true })
      .fill("secret123");
    await dlg.getByRole("button", { name: "创建", exact: true }).click();
    await expect(dlg).toHaveCount(0);
    const poolTok = (await login(pool, "secret123")).token!;
    const poolMe = (await (
      await fetch(`${config.apiURL}/api/members/me`, {
        headers: { Authorization: `Bearer ${poolTok}` },
      })
    ).json()) as { projectRoles: unknown[] };
    expect(poolMe.projectRoles).toEqual([]);

    // 409 透传:同 username 再建 → 框内红字、框不关
    dlg = await openAcct();
    await dlg
      .getByRole("textbox", { name: "显示名", exact: true })
      .fill(`${ed}2`);
    await dlg.getByRole("textbox", { name: "用户名", exact: true }).fill(ed);
    await dlg
      .getByRole("textbox", { name: "密码", exact: true })
      .fill("secret123");
    await dlg.getByRole("button", { name: "创建", exact: true }).click();
    await expect(dlg.getByText(`用户名已被占用:${ed}`)).toBeVisible();
    await dlg.getByRole("button", { name: "取消", exact: true }).click();
    await expect(dlg).toHaveCount(0);

    // 池内重置密码(pool 行)→ 旧密 401、新密 200
    const poolRow = hub
      .locator(".MuiStack-root")
      .filter({ hasText: pool })
      .filter({ has: page.getByRole("button", { name: "移除", exact: true }) })
      .last();
    await poolRow
      .getByRole("button", { name: "重置密码", exact: true })
      .click();
    const reset = page.getByRole("dialog").filter({ hasText: "重置密码:" });
    await reset
      .getByRole("textbox", { name: "新密码", exact: true })
      .fill("newsecret123");
    await reset.getByRole("button", { name: "重置", exact: true }).click();
    await expect(reset).toHaveCount(0);
    expect((await login(pool, "secret123")).status).toBe(401);
    expect((await login(pool, "newsecret123")).status).toBe(200);

    // 游客:直访 → 403 页(URL 不变);首页空态 + 无创建表单
    // admin 页的 injectToken init script 每次导航都把 admin token 塞回,游客必须用新 context
    const pg = await ctx.newPage();
    await uiLoginAs(pg, guest, "secret123");
    await expect(pg).toHaveURL(/\/$/);
    await expect(pg.getByText("你还没有加入任何项目。")).toBeVisible();
    await expect(
      pg.getByRole("button", { name: "创建项目", exact: true }),
    ).toHaveCount(0);
    await pg.goto(`/p/${key}`);
    await expect(pg.getByText("无权访问该页面。")).toBeVisible();
    await expect(pg).toHaveURL(new RegExp(`/p/${key}$`));
  } finally {
    await ctx.close();
    await apiDeleteAccount(guestId).catch(() => {});
  }
});

// YPJ-369(spec 0240 §8):被单点规则踢出的 401 → 登录页带 reason 提示。
// 8082 e2e 后端关单点(YANGZHOU_AUTH_n_ENABLED=false),真两次登录产不出该 code;
// 产出侧由 integrationTest 守(AuthApiTest),此处用路由拦截覆盖前端消费侧。
test("被踢会话 → 登录页显示「该账号已在别处登录」", async ({ page }) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  await injectToken(page);
  await page.route("**/api/projects**", (route) =>
    route.fulfill({
      status: 401,
      contentType: "application/json",
      body: JSON.stringify({
        code: "SESSION_REPLACED",
        message: "该账号已在别处登录",
      }),
    }),
  );
  await page.goto(`/p/${key}`);
  await expect(page).toHaveURL(/\/login\?reason=session-replaced$/);
  await expect(page.getByText("该账号已在别处登录")).toBeVisible();
});
