// YPJ-620(spec 0395):正文 `KEY-编号` 引用渲染——命中可点跳转、不存在保持纯文本、代码块内不链接。
import { expect, test } from "./support/fixtures";
import { apiCreateItem } from "./support/helpers";

const body = (page: import("@playwright/test").Page) =>
  page.getByTestId("markdown-body").first();

test("段落引用:渲染 key+标题,点击跳到被引用条目", async ({
  page,
  projectKey,
}) => {
  const targetId = await apiCreateItem(projectKey, "620 被引用条目", {});
  const itemId = await apiCreateItem(projectKey, "620 引用方", {
    description: "见引用说明",
  });
  // 用 API 写入精确正文(编号由建票顺序决定,读列表拿 key)
  const res = await page.request.get(
    `/api/projects/${projectKey}/items?limit=200`,
  );
  const items = (await res.json()).items as {
    itemId: string;
    number: string;
  }[];
  const target = items.find((i) => i.itemId === targetId)!;
  await page.request.patch(`/api/items/${itemId}`, {
    data: { description: `详见 ${target.number} 的说明` },
  });

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  const link = body(page).locator(`a[href="/p/${projectKey}/i/${targetId}"]`);
  await expect(link).toBeVisible();
  await expect(link).toContainText(target.number);
  await expect(link).toContainText("620 被引用条目");

  await link.click();
  await expect(page).toHaveURL(new RegExp(`/i/${targetId}$`));
});

test("不存在的编号保持纯文本,不出详情链接", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "620 悬空引用", {
    description: `见 ${projectKey}-99999 与 ${projectKey}-1`,
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await expect(body(page)).toContainText(`${projectKey}-99999`);
  await expect(
    body(page).locator(`a:has-text("${projectKey}-99999")`),
  ).toHaveCount(0);
});

test("代码块内的编号不渲染为链接", async ({ page, projectKey }) => {
  const targetId = await apiCreateItem(projectKey, "620 代码块目标", {});
  const itemId = await apiCreateItem(projectKey, "620 代码块引用", {});
  const res = await page.request.get(
    `/api/projects/${projectKey}/items?limit=200`,
  );
  const number = (
    (await res.json()).items as { itemId: string; number: string }[]
  ).find((i) => i.itemId === targetId)!.number;
  await page.request.patch(`/api/items/${itemId}`, {
    data: { description: "```\n" + number + "\n```" },
  });

  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await expect(
    body(page).locator(`a[href="/p/${projectKey}/i/${targetId}"]`),
  ).toHaveCount(0);
  await expect(body(page).locator("code")).toContainText(number);
});
