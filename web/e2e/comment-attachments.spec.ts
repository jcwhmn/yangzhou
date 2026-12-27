// YPJ-616(spec 0388 S2):评论编辑器内粘贴图片 → 草稿 chip → 上传完成解禁发送 → 评论带缩略图。
// 编辑器粘贴链按 0301 既有语义:文件走 onPasteFiles 上传,不落正文。
import { expect } from "./support/fixtures";
import { test } from "./support/fixtures";
import { apiAssignMe, apiCreateItem } from "./support/helpers";

// 1x1 PNG(最小合法图,量小不占仓)
const PIXEL =
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

test("评论编辑器粘贴图片:草稿 chip → 上传完成可发 → 评论缩略图", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "616 评论贴图");
  await apiAssignMe(itemId);
  // presign PUT 直传 rustfs:rustfs 的 S3 CORS 白名单不含 e2e 前端口(3003)→ 浏览器预检 403。
  // PUT 只兜掉「存储直传」这一跳,其余全真(register/发送/缩略图 GET)。
  await page.route("**/yangzhou-test/attachments/**", (route) =>
    route.request().method() === "PUT"
      ? route.fulfill({ status: 200, body: "" })
      : route.continue(),
  );
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  const editor = page.getByTestId("comment-editor");
  await expect(editor).toBeVisible();

  // 合成 paste 事件:走编辑器 editorProps.handlePaste → onPasteFiles(与真实剪贴板同路径)
  await page.evaluate((b64) => {
    const bytes = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
    const dt = new DataTransfer();
    dt.items.add(new File([bytes], "e2e-pixel.png", { type: "image/png" }));
    document.querySelector('[data-testid="comment-editor"]')?.dispatchEvent(
      new ClipboardEvent("paste", {
        clipboardData: dt,
        bubbles: true,
        cancelable: true,
      }),
    );
  }, PIXEL);

  // 草稿 chip 立即出现(上传中),正文不被混入文件名
  await expect(page.getByText(/e2e-pixel\.png/)).toBeVisible();
  await expect(editor).not.toContainText("e2e-pixel.png");

  await editor.click();
  await page.keyboard.type("贴图评论");
  const send = page.getByRole("button", { name: "发送" });
  // 上传中禁发 → 上传完成解禁
  await expect(send).toBeEnabled({ timeout: 20_000 });
  await expect(page.getByText(/e2e-pixel\.png.*上传中/)).toHaveCount(0);

  await send.click();
  await expect(page.getByText("贴图评论")).toBeVisible();
  await expect(page.getByRole("img", { name: "e2e-pixel.png" })).toBeVisible();
});

// spec 0388 S3:0386 草稿提示行 → 恢复进编辑器;发送成功 → 编辑器清空(外部 value 回灌)
test("评论草稿:刷新后恢复进编辑器,发送成功编辑器清空", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "616 评论草稿");
  await apiAssignMe(itemId);
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  const editor = page.getByTestId("comment-editor");
  await editor.click();
  await page.keyboard.type("DRAFT-CMT-E2E");
  await page.waitForTimeout(800); // 节流 500ms 落盘

  await page.reload();
  await page.getByText("有未发送的草稿").first().waitFor();
  await page.getByRole("button", { name: "恢复草稿" }).first().click();
  await expect(page.getByText("有未发送的草稿")).toHaveCount(0);
  await expect(editor).toHaveText(/DRAFT-CMT-E2E/);

  await page.getByRole("button", { name: "发送" }).click();
  await expect(page.getByText("DRAFT-CMT-E2E")).toBeVisible();
  await expect(editor).toHaveText("");
});
