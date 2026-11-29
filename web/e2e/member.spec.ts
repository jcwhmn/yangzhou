// 成员池:项目内加成员,按非终态 item 分色
import { randomUUID } from "node:crypto";
import { expect, test } from "./support/fixtures";
import {
  apiAddPoolMember,
  apiAssignMe,
  apiCreateAccount,
  apiCreateItem,
  apiCreateMember,
  apiProjectId,
  apiSetMemberStatus,
} from "./support/helpers";

test("V11 成员池色点——有非终态 item 🟢,无 ⚪ @smoke", async ({
  page,
  projectKey,
}) => {
  // 成员名带随机后缀(A64):与 item-assign 的共享名 小王 撞名会让 UI 建成员 409,池内无行
  const memberName = `小王 ${randomUUID().slice(0, 8)}`;
  await apiCreateMember(memberName); // 虚拟成员,先 API 预置
  // me 名下放一个非终态 item → 🟢
  const itemId = await apiCreateItem(projectKey, "E2E 池 item");
  await apiAssignMe(itemId);
  await page.goto(`/p/${projectKey}`);
  // YPJ-187:成员池入口 = 顶栏 ⚙ → 成员节
  await page.getByRole("button", { name: "项目设置" }).click();
  const hub = page.getByRole("dialog");
  await hub.getByRole("button", { name: "项目成员池" }).click();
  await hub.getByText(`+ ${memberName}`, { exact: true }).click(); // me 已随建项目自动入池(0047),不再手加
  await expect(page.getByLabel("进行中")).toHaveCount(1);
  await expect(page.getByLabel("空闲")).toHaveCount(1);
});

// YPJ-316(spec 0193):禁用池成员灰显不消失 + 已停用 chip + 授/收按钮隐藏;复职即恢复
test("禁用池成员灰显+已停用chip+授收隐藏,复职回来 @smoke", async ({
  page,
  projectKey,
}) => {
  const memberName = `小李 ${randomUUID().slice(0, 8)}`;
  const username = `li_${randomUUID().slice(0, 8)}`;
  const memberId = await apiCreateAccount(username, "secret12345", [
    await apiProjectId(projectKey),
  ]);
  await apiAddPoolMember(projectKey, memberId);

  const hub = page.getByRole("dialog");
  const openPanel = async () => {
    await page.goto(`/p/${projectKey}`);
    await page.getByRole("button", { name: "项目设置" }).click();
    await hub.getByRole("button", { name: "项目成员池" }).click();
  };
  await openPanel();
  // 禁用前:新成员行正常,授 lead 恰一处(me 行 lead 只出收回 lead)
  await expect(hub.getByText(memberName, { exact: true })).toBeVisible();
  await expect(hub.getByRole("button", { name: "授 lead" })).toHaveCount(1);

  // 禁用:行不消失(变灰),已停用 chip 在,授/收全隐(me 行收回 lead 仍在 = 恰 1)
  await apiSetMemberStatus(memberId, "disabled");
  await openPanel();
  await expect(hub.getByText(memberName, { exact: true })).toBeVisible();
  await expect(hub.getByText("已停用")).toBeVisible();
  await expect(hub.getByRole("button", { name: "授 lead" })).toHaveCount(0);
  await expect(hub.getByRole("button", { name: "收回 lead" })).toHaveCount(1);

  // 复职:按钮回来、chip 消失
  await apiSetMemberStatus(memberId, "active");
  await openPanel();
  await expect(hub.getByRole("button", { name: "授 lead" })).toHaveCount(1);
  await expect(hub.getByText("已停用")).toHaveCount(0);
});
