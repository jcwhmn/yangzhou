// YPJ-516(spec 0302 §2.6):S6a 整条平移 —— 月视图 3 天条拖到目标格,时长保持、落位即时。
// HTML5 DnD 用 dispatchEvent 同页派发(载荷走 React state,不依赖 dataTransfer)。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem, apiCreateSprint } from "./support/helpers";

const d = (offset: number) => {
  const t = new Date();
  t.setDate(t.getDate() + offset);
  const m = String(t.getMonth() + 1).padStart(2, "0");
  const day = String(t.getDate()).padStart(2, "0");
  return `${t.getFullYear()}-${m}-${day}`;
};

test("S6a 月视图整条平移:落位目标格 + 时长保持 + 原格消失", async ({
  page,
  projectKey,
}) => {
  const title = `E2E 平移条 ${Date.now()}`;
  const itemId = await apiCreateItem(projectKey, title);
  // 3 天窗口:start=今天 T09:00,due=+2 天 T18:00(wall 项目,格落点整 0 点,Δ 按天)
  await apiCall("PATCH", `/api/items/${itemId}`, {
    startDate: `${d(0)}T09:00`,
    dueDate: `${d(2)}T18:00`,
  });
  // 日历数据源 = 甘特同源,缺省 scope=board;新建票未拉入不在 board 范围 →
  // 建 active sprint 并把票挂进组(无预估不铺算,日期不动;board = active sprint 成员)
  const groupId = await apiCreateSprint(projectKey, "E2E 拖拽 sprint");
  await apiCall(
    "POST",
    `/api/projects/${projectKey}/groups/${groupId}/actions/start`,
    {},
  );
  await apiCall("PUT", `/api/items/${itemId}/group-membership`, {
    groupId,
    groupType: "sprint",
  });

  await page.goto(`/p/${projectKey}/calendar`);
  const bar = page.locator(`[title*="${title}"]`).first();
  await expect(
    page.locator(`[data-day="${d(0)}"]`, { hasText: title }),
  ).toBeVisible();

  // 平移 +7 天:dragstart(源条)→ drop(目标格);先 dragover 许可(真实浏览器序列)
  const dst = page.locator(`[data-day="${d(7)}"]`);
  await bar.dispatchEvent("dragstart");
  await dst.dispatchEvent("dragover");
  await dst.dispatchEvent("drop");

  // 落位即时(乐观更新):目标格有、原格无
  await expect(
    page.locator(`[data-day="${d(7)}"]`, { hasText: title }),
  ).toBeVisible();
  await expect(
    page.locator(`[data-day="${d(0)}"]`, { hasText: title }),
  ).toHaveCount(0);

  // 时长保持:等 PATCH 落库后复核(拖拽 PATCH 与断言异步,轮询到服务端真值)
  await expect
    .poll(async () => {
      const it = await apiCall<{
        startDate: string | null;
        dueDate: string | null;
      }>("GET", `/api/items/${itemId}`);
      return `${it.startDate?.slice(0, 10)}|${it.dueDate?.slice(0, 10)}`;
    })
    .toBe(`${d(7)}|${d(9)}`);
});
