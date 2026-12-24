// spec 0402(YPJ-634):描述历史 diff 折叠 + 恢复(读 item_activity,恢复 = 正常 PATCH)
// spec 0410(YPJ-653):恢复入口只在展开后出现;文案「回到这次修改之前」(恢复的是 oldValue)
import { expect, test, type Page } from "@playwright/test";
import {
  apiCall,
  apiCreateItem,
  apiCreateProject,
  apiToken,
  patchContext,
  uniqueKey,
} from "./support/helpers";

test.beforeEach(({ page }) => patchContext(page.context()));

async function acceptConfirm(page: Page) {
  await page.evaluate(() => {
    window.confirm = () => true;
  });
}

test("634 活动流描述变更折叠 diff + 回到这次修改之前", async ({ page }) => {
  const key = uniqueKey();
  await apiCreateProject(key);
  const itemId = await apiCreateItem(key, "描述历史票");
  const token = await apiToken();
  // 旁路改两次描述:活动流应有两条 description_changed,最新条 old=v1/new=v2
  await apiCall("PATCH", `/api/items/${itemId}`, {
    description: "第一版正文",
  });
  await apiCall("PATCH", `/api/items/${itemId}`, {
    description: "第一版正文\n第二版追加",
  });
  await page.goto("/login");
  await page.evaluate((t) => localStorage.setItem("yz-token", t), token);
  await page.goto(`/p/${key}/i/${itemId}`);
  await page.getByRole("tab", { name: "日志" }).click();

  // 折叠条出现,不再内联刷屏(注意:描述只读区本来就含正文文本,只能断言活动流内联 old→new 模式不存在)
  const folded = page.getByText(/描述已修改\(\+\d+ −\d+ 行\)/);
  await expect(folded).toHaveCount(2);
  await expect(page.getByText(/第一版正文 → 第二版追加/)).toHaveCount(0);

  // 展开最新条 diff:新增行可见
  await acceptConfirm(page);
  await folded.first().click();
  // 展开最新条 diff:新增行可见(锚定 diff 区;描述只读区同文,整页查会 strict 冲突)
  const diff = page.getByTestId("description-diff");
  await expect(diff.getByText("第二版追加")).toBeVisible();

  // YPJ-653:展开后才有恢复入口;点它 → 描述回到 old_value(=第一版正文),活动流多一条
  await page.getByRole("button", { name: "回到这次修改之前" }).first().click();
  // 恢复后:描述只读区回到目标版本;旧展开的 diff 因 key 未变保持展开(合法 UI 态),整页 count 0 不可用
  await expect(
    page.getByTestId("markdown-body").getByText(/^第一版正文$/),
  ).toBeVisible();
  await expect(
    page.getByTestId("markdown-body").getByText("第二版追加"),
  ).toHaveCount(0);
  await expect(folded).toHaveCount(3);
});
