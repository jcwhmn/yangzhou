// YPJ-466(spec 0397 §4):item 附件主路径——上传(主列入口)→ 列表 → 下载 → 删除。
// presigned PUT 直传会被 rustfs 的 CORS 白名单挡(616 同款注释,白名单不含 3003)→ 只兜存储那一跳,
// register / 列表 / download-url / 删除全真。
import { expect, test } from "./support/fixtures";
import { apiCall, apiCreateItem } from "./support/helpers";

// 1x1 PNG(与 616 评论贴图同款最小编码)
const PIXEL = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("item 附件:上传 → 列表 → 下载 → 删除", async ({ page, projectKey }) => {
  await page.route("**/yangzhou-test/attachments/**", (route) =>
    route.request().method() === "PUT"
      ? route.fulfill({ status: 200, body: "" })
      : route.continue(),
  );
  const itemId = await apiCreateItem(projectKey, "466 附件主路径");
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  // 空态:附件区整块隐藏(513 改版:有附件才出)
  await expect(page.getByTestId("attachment-row")).toHaveCount(0);

  // 上传:主列「上传附件」→ 原生文件选择框(用户主路径,不走 API 预置)
  const chooser = page.waitForEvent("filechooser");
  await page.getByRole("button", { name: "上传附件" }).first().click();
  await (
    await chooser
  ).setFiles({
    name: "e2e-466.png",
    mimeType: "image/png",
    buffer: PIXEL,
  });

  const row = page.getByTestId("attachment-row");
  await expect(row).toHaveCount(1);
  await expect(row).toContainText("e2e-466.png");

  // 下载:后端签出 presigned URL 即通过(字节链路归 CLI/api.http 真跑,浏览器侧受 CORS 限制)
  const signed = page.waitForResponse(
    (r) => r.url().includes("/download-url") && r.status() === 200,
  );
  await row.getByRole("button", { name: "下载" }).click();
  await signed;

  // 删除:确认框 → 列表空 → 附件区整块隐藏
  page.once("dialog", (d) => d.accept());
  await row.getByRole("button", { name: "删除" }).click();
  await expect(page.getByTestId("attachment-row")).toHaveCount(0);
  await expect(page.getByText("e2e-466.png")).toHaveCount(0);

  // 服务端也真的没了(防「UI 只是没刷新」)
  const left = await apiCall<unknown[]>(
    "GET",
    `/api/items/${itemId}/attachments`,
  );
  expect(left).toEqual([]);
});
