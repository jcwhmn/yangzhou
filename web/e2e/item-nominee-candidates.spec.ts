// spec 0427(YPJ-659):提名候选——按缺门排序、WIP 预警、点选不落笔、发送才落笔。
import { randomUUID } from "node:crypto";
import { expect, test } from "./support/fixtures";
import {
  apiAddPoolMember,
  apiCall,
  apiCreateItem,
  apiCreateMember,
  apiMeId,
} from "./support/helpers";

test("候选列表按缺门升序、WIP 满预警、点选不发 POST 发送才落", async ({
  page,
  projectKey,
}) => {
  test.slow(); // 能力 PUT 触发 recomputeWorkspace,胖测试库下耗时
  const attr = `候选技能 ${randomUUID().slice(0, 8)}`;
  await apiCall("POST", "/api/attributes", {
    name: attr,
    kind: "skill",
    leveled: true,
  });
  await apiCall("PUT", `/api/members/${await apiMeId()}/capabilities`, {
    attribute: attr,
    level: 3,
  });
  await apiCreateMember("候选甲");
  await apiCreateMember("候选乙");
  const members = await apiCall<{ memberId: string; displayName: string }[]>(
    "GET",
    "/api/members",
  );
  const aId = members.find((m) => m.displayName === "候选甲")!.memberId;
  const bId = members.find((m) => m.displayName === "候选乙")!.memberId;
  await apiCall("PUT", `/api/members/${aId}/capabilities`, {
    attribute: attr,
    level: 1,
  });
  await apiAddPoolMember(projectKey, aId);
  await apiAddPoolMember(projectKey, bId);

  // 甲持有 3 张 In Progress(先无主入列再指派,绕开开工闸) → 负载满
  const statuses = (
    await apiCall<{ statuses: { statusId: string; name: string }[] }>(
      "GET",
      `/api/projects/${projectKey}`,
    )
  ).statuses;
  const inProgress = statuses.find((s) => s.name === "In Progress")!.statusId;
  for (let i = 0; i < 3; i++) {
    const id = await apiCreateItem(projectKey, `甲负载票 ${i}`);
    await apiCall("PATCH", `/api/items/${id}`, { statusItemId: inProgress });
    await apiCall("PUT", `/api/items/${id}/assignee`, {
      assigneeItemId: aId,
    });
  }

  const itemId = await apiCreateItem(projectKey, "候选排序票");
  await apiCall("PUT", `/api/items/${itemId}/requirements`, {
    requirements: [{ attribute: attr, minLevel: 2 }],
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const section = page.getByTestId("nomination-section");
  await section.getByRole("button", { name: "提名" }).click();
  await section.getByRole("combobox", { name: "角色" }).click();
  await page.getByRole("option", { name: "开发" }).click();

  const rows = section.getByTestId("candidate-row");
  await expect(rows.first()).toBeVisible();
  const texts = await rows.allTextContents();
  const aIdx = texts.findIndex((x) => x.includes("候选甲"));
  const bIdx = texts.findIndex((x) => x.includes("候选乙"));
  expect(aIdx).toBeGreaterThanOrEqual(0);
  expect(bIdx).toBeGreaterThan(aIdx); // 甲缺门少 → 排在乙前
  const rowA = rows.filter({ hasText: "候选甲" });
  await expect(rowA).toContainText("负载满");
  await expect(rowA).toContainText("进行中 3 张");
  await expect(rows.filter({ hasText: "候选乙" })).not.toContainText("负载满");

  // 点候选只高亮选中:待处理提名不变
  const before = await apiCall<unknown[]>(
    "GET",
    `/api/items/${itemId}/nominations?status=pending`,
  );
  await rowA.click();
  const after = await apiCall<unknown[]>(
    "GET",
    `/api/items/${itemId}/nominations?status=pending`,
  );
  expect(after.length).toBe(before.length);

  await section.getByRole("button", { name: "发送提名" }).click();
  await expect(section.getByText("等待 候选甲 回复")).toBeVisible();
});
