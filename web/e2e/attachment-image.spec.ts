// YPJ-621(spec 0401 S3):附件内联图主路径——slash /图片 上传插入 → 保存 → 只读区内联 <img>(302 规范引用直取);
// 外链图片不加载,降级链接文本(D4)。上传 PUT 直传 rustfs 兜掉(见 616 同款 CORS 注记),其余全真。
import { expect, test } from "./support/fixtures";
import { apiCreateItem } from "./support/helpers";

// 评论编辑器(YPJ-616)也挂 ProseMirror,须圈定描述编辑器自身 class(A157 同类失配)
const editor = (page: import("@playwright/test").Page) =>
  page.locator(".ProseMirror.yz-desc-editor");

// 1x1 PNG(最小合法图,量小不占仓)
const PIXEL =
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

test("slash /图片:选文件上传 → 描述插内联引用 → 保存后渲染 <img> 指向规范引用 URL", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "621 slash 图片", {
    description: "",
  });
  // presign PUT 直传 rustfs:CORS 白名单不含 e2e 前端口 → 浏览器预检 403,兜掉「存储直传」一跳
  await page.route("**/yangzhou/attachments/**", (route) =>
    route.request().method() === "PUT"
      ? route.fulfill({ status: 200, body: "" })
      : route.continue(),
  );
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  await page.getByTestId("desc-edit").click();
  const ed = editor(page);
  await expect(ed).toBeVisible();
  await ed.click();
  await page.keyboard.type("/图片");
  await expect(page.getByTestId("slash-menu")).toBeVisible();
  await page.getByTestId("slash-item-image").click();

  // slash 命令弹文件选择(input 已挂 DOM)→ 真实 filechooser 路径喂 PNG
  const chooser = await page.waitForEvent("filechooser");
  await chooser.setFiles({
    name: "e2e-pixel.png",
    mimeType: "image/png",
    buffer: Buffer.from(PIXEL, "base64"),
  });

  // 上传完成 → 光标处插入 ![文件名](规范URL);触发串 /图片 已被引擎删除
  await expect(ed).toContainText("![e2e-pixel.png](/api/items/", {
    timeout: 20_000,
  });
  await expect(ed).not.toContainText("/图片");

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  const img = preview.getByRole("img", { name: "e2e-pixel.png" });
  await expect(img).toBeVisible();
  await expect(img).toHaveAttribute(
    "src",
    /\/api\/items\/[0-9a-f-]{36}\/attachments\/[0-9a-f-]{36}$/,
  );
});

test("外链图片不加载:降级为链接文本(D4)", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "621 外链图片", {
    description: "![外图](https://example.com/a.png)",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  const preview = page.getByTestId("markdown-body").first();
  await expect(preview).toContainText("外图");
  await expect(preview.getByRole("img")).toHaveCount(0);
  await expect(preview.getByRole("link", { name: "外图" })).toBeVisible();
});
