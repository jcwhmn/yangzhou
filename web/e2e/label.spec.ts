// YPJ-320(spec 0197):item 标签——详情右栏打标(含回车就地新建 label)+ 看板卡 chip + 表格按标签过滤
import { expect, test } from "./support/fixtures";
import {
  apiCall,
  apiCreateItem,
  apiCreateSprint,
  uniqueKey,
} from "./support/helpers";

test("标签:右栏打标 → 看板卡 chip → 表格过滤 @smoke", async ({
  page,
  projectKey,
}) => {
  const tag = uniqueKey();
  const l1 = `perf-${tag}`; // 走 API 预建
  const l2 = `test-${tag}`; // 走右栏回车就地新建
  await apiCall("POST", "/api/attributes", { name: l1, kind: "label" });
  const a = await apiCreateItem(projectKey, `LB 有标签 ${tag}`, {
    estimate: true,
  });
  const b = await apiCreateItem(projectKey, `LB 无标签 ${tag}`, {
    estimate: true,
  });
  // 看板卡只渲染 active sprint 成员(board.spec 同款)
  const sprintId = await apiCreateSprint(projectKey, `LB Sprint ${tag}`);
  for (const id of [a, b]) {
    await apiCall("PUT", `/api/items/${id}/group-membership`, {
      groupId: sprintId,
      groupType: "sprint",
    });
  }
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprintId}/actions/start`,
    {},
  );

  // ① 详情右栏:编辑 → 选已有 + 回车新建 → 保存
  await page.goto(`/p/${projectKey}/i/${a}`);
  const section = page.getByTestId("labels-section");
  await section.getByRole("button", { name: "编辑", exact: true }).click();
  const box = section.getByRole("combobox", { name: "标签", exact: true });
  await box.click();
  await page.getByRole("option", { name: l1, exact: true }).click();
  await box.fill(l2);
  // YPJ-322(spec 0269 c):词表外名字回车不再顺手建,须点显式「+ 新建」
  await box.press("Enter"); // 先试回车:不应进 draft
  await expect(section.getByText(l2, { exact: true })).toHaveCount(0);
  await page.getByRole("option", { name: `+ 新建「${l2}」` }).click();
  await section.getByRole("button", { name: "保存", exact: true }).click();
  // 批量保存是异步的:等退出编辑态(「编辑」按钮回来)再查 API,否则 draft chips 会假绿
  await expect(
    section.getByRole("button", { name: "编辑", exact: true }),
  ).toBeVisible();
  await expect(section.getByText(l1, { exact: true })).toBeVisible();
  await expect(section.getByText(l2, { exact: true })).toBeVisible();

  // 就地新建落库为 label 类词表
  const attrs = await apiCall<{ name: string; kind: string }[]>(
    "GET",
    "/api/attributes",
  );
  expect(attrs.find((x) => x.name === l2)?.kind).toBe("label");
  const detail = await apiCall<{ labels: string[] }>("GET", `/api/items/${a}`);
  expect(detail.labels).toEqual([l1, l2].sort());

  // ② 看板卡:标签改为计数标签(spec 0307/YPJ-521),全量进 tooltip
  await page.goto(`/p/${projectKey}/board`);
  const labelTag = page.getByTestId("card-labels");
  await expect(labelTag).toHaveCount(1); // 只有打标那张卡有
  await expect(labelTag).toHaveText("签 2");
  await labelTag.hover();
  await expect(page.getByText([l1, l2].sort().join(" · "))).toBeVisible();

  // ③ 表格:标签列 + 多选过滤(AND)
  await page.goto(`/p/${projectKey}/table`);
  await expect(page.getByText(l1, { exact: true })).toBeVisible();
  const filter = page.getByRole("combobox", { name: "标签", exact: true });
  await filter.click();
  await page.getByRole("option", { name: l1, exact: true }).click();
  await page.keyboard.press("Escape");
  await expect(page.getByText(`LB 有标签 ${tag}`)).toBeVisible();
  await expect(page.getByText(`LB 无标签 ${tag}`)).toHaveCount(0);
  await filter.click();
  await page.getByRole("option", { name: l2, exact: true }).click();
  await page.keyboard.press("Escape");
  await expect(page.getByText(`LB 有标签 ${tag}`)).toBeVisible();
  expect(b).toBeTruthy(); // b 全程无标签,过滤后不可见已断言
});

// YPJ-322(spec 0269 a):输入整串含逗号 → 保存拆成多标签
test("逗号拆分:输入 a,b 保存 → 两个标签", async ({ page, projectKey }) => {
  const tag = uniqueKey();
  const la = `ca-${tag}`;
  const lb = `cb-${tag}`;
  const id = await apiCreateItem(projectKey, `LB 逗号 ${tag}`, {
    estimate: true,
  });

  await page.goto(`/p/${projectKey}/i/${id}`);
  const section = page.getByTestId("labels-section");
  await section.getByRole("button", { name: "编辑", exact: true }).click();
  const box = section.getByRole("combobox", { name: "标签", exact: true });
  await box.fill(`${la},${lb}`);
  await section.getByRole("button", { name: "保存", exact: true }).click();
  await expect(
    section.getByRole("button", { name: "编辑", exact: true }),
  ).toBeVisible();
  await expect(section.getByText(la, { exact: true })).toBeVisible();
  await expect(section.getByText(lb, { exact: true })).toBeVisible();

  // 落库为两个独立 label 词表 + item 挂两个标签
  const attrs = await apiCall<{ name: string; kind: string }[]>(
    "GET",
    "/api/attributes",
  );
  expect(attrs.find((x) => x.name === la)?.kind).toBe("label");
  expect(attrs.find((x) => x.name === lb)?.kind).toBe("label");
  const detail = await apiCall<{ labels: string[] }>("GET", `/api/items/${id}`);
  expect(detail.labels).toEqual([la, lb].sort());
});
