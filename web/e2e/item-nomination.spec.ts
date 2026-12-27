// spec 0422(YPJ-658):提名闭环三条主路径——提名→接受 / 提名→拒绝 / 提名→认领作废。
// 被提名者用独立浏览器会话(邀请注册即登录,invite-register.spec 同款);数据准备全走 API。
import { expect, test, type Page } from "@playwright/test";
import {
  apiCall,
  apiCreateAccount,
  apiCreateItem,
  apiProjectId,
  patchContext,
  uiLoginAs,
} from "./support/helpers";
import { test as projectTest } from "./support/fixtures";

type Invite = { inviteId: string; url: string };

/** 邀请注册一个项目内成员,返回其已登录页面(独立会话)。 */
async function newNomineeSession(
  browser: import("@playwright/test").Browser,
  projectKey: string,
  displayName: string,
): Promise<{ page: Page; displayName: string }> {
  const invite = await apiCall<Invite>(
    "POST",
    `/api/projects/${projectKey}/invites`,
    {},
  );
  const ctx = await browser.newContext();
  await patchContext(ctx);
  const nominee = await ctx.newPage();
  await nominee.goto(`/register#token=${invite.url.split("token=")[1]}`);
  // 用户名只收 ASCII(3–32 位字母/数字/_/-);显示名工作区内唯一,retry 不清库 → 带随机后缀防撞
  const username = `nom-${Math.random().toString(36).slice(2, 10)}`;
  const uniqueName = `${displayName}-${Math.random().toString(36).slice(2, 6)}`;
  await nominee.getByLabel(/用户名/).fill(username);
  await nominee.getByLabel(/密码/).fill("secret123");
  await nominee.getByLabel("显示名").fill(uniqueName);
  await nominee.getByRole("button", { name: "注册并加入项目" }).click();
  await expect(nominee).toHaveURL(/\/$|\/p\//);
  return { page: nominee, displayName: uniqueName };
}

async function nominateFromDetail(
  page: Page,
  projectKey: string,
  itemId: string,
  displayName: string,
  roleLabel: string,
) {
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const section = page.getByTestId("nomination-section");
  await section.getByRole("button", { name: "提名" }).click();
  // spec 0427(YPJ-659):先选角色拉候选,点候选只选中,点发送才落笔
  await section.getByRole("combobox", { name: "角色" }).click();
  await page.getByRole("option", { name: roleLabel }).click();
  const row = section
    .getByTestId("candidate-row")
    .filter({ hasText: displayName });
  await expect(row).toBeVisible();
  await row.click();
  await section.getByRole("button", { name: "发送提名" }).click();
  await expect(section.getByText(`等待 ${displayName} 回复`)).toBeVisible();
}

projectTest(
  "提名→接受:被提名者通知中心接受,提名行消失",
  async ({ page, browser, projectKey }) => {
    const itemId = await apiCreateItem(projectKey, "提名接受票");
    const { page: nominee, displayName } = await newNomineeSession(
      browser,
      projectKey,
      "被提人甲",
    );
    await nominateFromDetail(page, projectKey, itemId, displayName, "QA");

    // 被提名者通知中心:提名邀请卡片 + 接受
    await nominee.goto("/notifications");
    await expect(nominee.getByText("提名邀请").first()).toBeVisible();
    await nominee.getByTestId("nomination-accept").click();
    // 接受后回执:卡片按钮消失(标记已读/刷新)
    await expect(nominee.getByTestId("nomination-accept")).toHaveCount(0);

    // 提名者视角:pending 行消失
    await page.reload();
    await expect(
      page
        .getByTestId("nomination-section")
        .getByText(`等待 ${displayName} 回复`),
    ).toHaveCount(0);
    await nominee.context().close();
  },
);

projectTest(
  "提名→拒绝:被提名者拒绝,票面提名行消失",
  async ({ page, browser, projectKey }) => {
    const itemId = await apiCreateItem(projectKey, "提名拒绝票");
    const { page: nominee, displayName } = await newNomineeSession(
      browser,
      projectKey,
      "被提人乙",
    );
    await nominateFromDetail(page, projectKey, itemId, displayName, "QA");

    await nominee.goto("/notifications");
    await expect(nominee.getByText("提名邀请").first()).toBeVisible();
    await nominee.getByTestId("nomination-decline").click();
    await expect(nominee.getByTestId("nomination-decline")).toHaveCount(0);

    await page.reload();
    await expect(
      page
        .getByTestId("nomination-section")
        .getByText(`等待 ${displayName} 回复`),
    ).toHaveCount(0);
    await nominee.context().close();
  },
);

projectTest(
  "提名→认领作废:他人认领后 pending 提名自动作废",
  async ({ page, browser, projectKey }) => {
    const itemId = await apiCreateItem(projectKey, "认领作废票");
    const { page: nominee, displayName } = await newNomineeSession(
      browser,
      projectKey,
      "认领人丙",
    );
    await nominateFromDetail(page, projectKey, itemId, displayName, "QA");

    // 被提名者自己认领(空票 assign 自己 = 认领)→ pending 提名 cancelled(reason=claimed)
    await nominee.goto(`/p/${projectKey}/i/${itemId}`);
    await nominee.getByText("分配", { exact: true }).click();
    await nominee.getByRole("button", { name: "分配给我" }).click();
    await expect(nominee.getByText(`👤 ${displayName}`)).toBeVisible();

    // 提名者视角:pending 行消失
    await page.reload();
    await expect(
      page
        .getByTestId("nomination-section")
        .getByText(`等待 ${displayName} 回复`),
    ).toHaveCount(0);
    await nominee.context().close();
  },
);

projectTest(
  "提名过期:通知中心不再可接受,票面可重新提名",
  async ({ page, browser, projectKey }) => {
    const itemId = await apiCreateItem(projectKey, "提名过期票");
    // 0 小时提名(建好即过期):UI 提名拿不到过期态,过期路径由 API 造数据
    const username = `exp-${Math.random().toString(36).slice(2, 10)}`;
    const nomineeId = await apiCreateAccount(username, "secret123", [
      await apiProjectId(projectKey),
    ]);
    const created = await apiCall<{ nominationId: string }>(
      "POST",
      `/api/items/${itemId}/nominations`,
      {
        nomineeMemberId: nomineeId,
        roleKey: "qa",
        target: "participant",
        expiresInHours: 0,
      },
    );

    // 被提名者:邀请卡片还在,但「接受」不在(读路径惰性过期)
    const ctx = await browser.newContext();
    patchContext(ctx);
    const nominee = await ctx.newPage();
    await uiLoginAs(nominee, username, "secret123");
    // uiLoginAs 只点登录不等待:立刻 goto 会打断登录请求,落在 /login
    await expect(nominee).toHaveURL(/\/$|\/p\//, { timeout: 15000 });
    await nominee.goto("/notifications");
    await expect(nominee.getByText("提名邀请").first()).toBeVisible();
    await expect(nominee.getByTestId("nomination-accept")).toHaveCount(0);
    // 过期提示(卡片仍在,按钮不在,给重提路径的指引)
    await expect(
      nominee.getByText("提名已过期,请到票面重新提名"),
    ).toBeVisible();

    // 过期后回执:端点返回 409 NOMINATION_EXPIRED(以被提名者自己的 token 直调,UI 已无按钮)
    const refused = await nominee.evaluate(async (nominationId: string) => {
      const token = localStorage.getItem("yz-token");
      const res = await fetch(`/api/nominations/${nominationId}/accept`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify({}),
      });
      return { status: res.status, body: await res.text() };
    }, created.nominationId);
    expect(refused.status).toBe(409);
    expect(refused.body).toContain("NOMINATION_EXPIRED");

    // 提名者票面:过期行不阻塞重提
    await nominateFromDetail(page, projectKey, itemId, username, "QA");
    await nominee.context().close();
  },
);
