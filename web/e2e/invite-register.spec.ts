// YPJ-292(spec 0248):邀请入池 → 被邀人自助注册全链(admin 经 API 发邀请,浏览器新会话注册落地)
import { expect, test } from "@playwright/test";
import { config } from "./config";
import {
  apiCall,
  apiCreateProject,
  apiToken,
  patchContext,
  uniqueKey,
} from "./support/helpers";

// spec 0272(YPJ-401):导航后等根壳水合完成(本文件不用 support/fixtures)
test.beforeEach(({ page }) => patchContext(page.context()));

type Invite = { inviteId: string; url: string };

test.describe.configure({ mode: "serial" });

test("发邀请 → 新会话注册 → 自动登录进项目 → 池可见新人", async ({
  page,
  request,
}) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const invite = await apiCall<Invite>(
    "POST",
    `/api/projects/${key}/invites`,
    {},
  );
  expect(invite.url).toContain("/register#token=");
  // url 的 origin 按生成请求的 Host 拼(e2e 直打 API → 8082);浏览器侧换前端 baseURL,只取 token
  const inviteToken = invite.url.split("token=")[1];

  // 无 token 直访 register → 公开页内联错误 + 提交禁用
  await page.goto("/register");
  await expect(page.getByText("缺少邀请 token")).toBeVisible();

  // 被邀人新会话(无既有登录态)走邀请链接(fragment 不进 HTTP 请求,spec 0284 §3.4)
  await page.goto(`/register#token=${inviteToken}`);
  await page.getByLabel(/用户名/).fill(`inv-${key.toLowerCase()}`);
  await page.getByLabel(/密码/).fill("secret123");
  await page.getByLabel("显示名").fill(`新人${key}`);
  await page.getByRole("button", { name: "注册并加入项目" }).click();
  // 落地:首页或直达项目(新人无 lastProjectKey → 首页)
  await expect(page).toHaveURL(/\/$|\/p\//);
  // 池可见新人
  const pool = await apiCall<{ displayName: string }[]>(
    "GET",
    `/api/projects/${key}/members`,
  );
  expect(pool.some((m) => m.displayName === `新人${key}`)).toBe(true);

  // 同 token 重复注册 → 409 文案就地
  await page.goto(`/register#token=${inviteToken}`);
  await page.getByLabel(/用户名/).fill(`inv2-${key.toLowerCase()}`);
  await page.getByLabel(/密码/).fill("secret123");
  await page.getByLabel("显示名").fill("第二人");
  await page.getByRole("button", { name: "注册并加入项目" }).click();
  await expect(page.getByText("邀请已使用")).toBeVisible();

  // 清场(新人留在池内,项目随删)
  await request.delete(`${config.apiURL}/api/projects/${key}?force=true`, {
    headers: { Authorization: `Bearer ${await apiToken()}` },
  });
});

test("撤销邀请后链接失效(404 文案)", async ({ page, request }) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const invite = await apiCall<Invite>(
    "POST",
    `/api/projects/${key}/invites`,
    {},
  );
  await apiCall("DELETE", `/api/projects/${key}/invites/${invite.inviteId}`);

  await page.goto(`/register#token=${invite.url.split("token=")[1]}`);
  await page.getByLabel(/用户名/).fill(`rev-${key.toLowerCase()}`);
  await page.getByLabel(/密码/).fill("secret123");
  await page.getByLabel("显示名").fill("撤销者");
  await page.getByRole("button", { name: "注册并加入项目" }).click();
  await expect(page.getByText("邀请无效")).toBeVisible();

  await request.delete(`${config.apiURL}/api/projects/${key}?force=true`, {
    headers: { Authorization: `Bearer ${await apiToken()}` },
  });
});

// YPJ-449(spec 0284):旧 ?token= 链接不再受理,给明确失效提示 + 提交禁用
test("旧 ?token= 链接 → 失效提示", async ({ page }) => {
  await page.goto("/register?token=legacy-query-token");
  await expect(page.getByText("旧格式链接不再支持")).toBeVisible();
  await expect(
    page.getByRole("button", { name: "注册并加入项目" }),
  ).toBeDisabled();
});
