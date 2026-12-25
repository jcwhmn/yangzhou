// spec 0424(YPJ-657):票详情参与人区——开工物化 developer;手动添加/移出参与者
import { randomUUID } from "node:crypto";
import { expect, test } from "./support/fixtures";
import {
  apiAddPoolMember,
  apiCall,
  apiCreateItem,
  apiCreateMember,
  openSelect,
  selectOption,
} from "./support/helpers";

test("开工后票面出现 developer 参与者(来源=工作流)", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "参与者开工票");
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await expect(page.getByTestId("participants-section")).toBeVisible();
  await expect(page.getByText("暂无参与人")).toBeVisible();

  await openSelect(page, "item 状态");
  await selectOption(page, "item 状态", "In Progress");
  await expect(page.getByText(/· 开发$/)).toBeVisible();
  await expect(
    page.getByTestId("participant-row").filter({ hasText: "工作流" }),
  ).toBeVisible();
});

test("手动添加与移出参与者", async ({ page, projectKey }) => {
  const name = `老二${randomUUID().slice(0, 4)}`;
  await apiCreateMember(name);
  const members = await apiCall<{ memberId: string; displayName: string }[]>(
    "GET",
    "/api/members",
  );
  const memberId = members.find((m) => m.displayName === name)!.memberId;
  await apiAddPoolMember(projectKey, memberId);
  const itemId = await apiCreateItem(projectKey, "参与者手动票");

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const section = page.getByTestId("participants-section");
  await section.getByRole("button", { name: "编辑" }).click();
  await section.getByRole("button", { name: "+ 添加" }).click();
  await openSelect(page, "成员");
  await selectOption(page, "成员", name);
  await openSelect(page, "角色");
  await selectOption(page, "角色", "QA");
  await section.getByRole("button", { name: "保存" }).click();

  await expect(section.getByText(`${name} · QA`)).toBeVisible();
  await expect(section.getByText("手动")).toBeVisible();

  await section.getByRole("button", { name: "编辑" }).click();
  await section.getByRole("button", { name: "移出" }).click();
  await section.getByRole("button", { name: "保存" }).click();
  await expect(section.getByText("暂无参与人")).toBeVisible();
});
