// YPJ-2 驾驶舱:首页跨项目聚合(今日名下/阻塞/昨日完成 + 活跃 sprint/进行中 milestone)
import { expect, test } from "./support/fixtures";
import {
  apiAssignMe,
  apiCall,
  apiCreateItem,
  HYDRATED,
} from "./support/helpers";

test("驾驶舱聚合——我的 items、活跃 sprint、进行中 milestone @smoke", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "驾驶舱聚合任务");
  await apiAssignMe(itemId);
  const sprint = await apiCall<{ groupId: string }>(
    "POST",
    `/api/projects/${projectKey}/groups`,
    {
      typeKey: "sprint",
      name: `驾驶舱冲刺 ${projectKey}`,
      startDate: null,
      endDate: null,
    },
  );
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${sprint.groupId}/actions/start`,
    {},
  );
  const ms = await apiCall<{ milestoneId: string }>(
    "POST",
    `/api/projects/${projectKey}/milestones`,
    {
      name: `驾驶舱里程碑 ${projectKey}`,
    },
  );
  await apiCall(
    "PATCH",
    `/api/projects/${projectKey}/milestones/${ms.milestoneId}`,
    { status: "in_progress" },
  );

  await page.goto("/");
  // spec 0272:水合基线——信号没了,其余 spec 的导航等待会静默退化
  await expect(page.locator(HYDRATED)).toHaveCount(1);
  // 满载下 dev server 首次编译 "/" 可能超 10s(spec 0235 同款宽限)
  await expect(page.getByText("今日名下")).toBeVisible({ timeout: 30000 });
  // 473 起认领产生通知,同名 item 也出现在「最近动态」→ 断言限定今日名下卡片内
  await expect(
    page
      .locator(".MuiCard-root", { hasText: "今日名下" })
      .getByText(`${projectKey}-1驾驶舱聚合任务`),
  ).toBeVisible();
  await expect(page.getByText(`驾驶舱冲刺 ${projectKey}`)).toBeVisible();
  await expect(page.getByText(`驾驶舱里程碑 ${projectKey}`)).toBeVisible();
});
