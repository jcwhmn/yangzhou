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
  // presign 直传 rustfs:CORS 白名单不含 e2e 前端口 → PUT 兑掉(200 空体,rustfs 里无对象);
  // 因此 GET(presigned,img src)也必须兑掉返回 PNG——否则 404 触发 onerror,组件会合法降级(四轮返工实锤)
  await page.route("**/yangzhou-test/attachments/**", (route) => {
    const method = route.request().method();
    if (method === "PUT") return route.fulfill({ status: 200, body: "" });
    if (method === "GET")
      return route.fulfill({
        status: 200,
        body: Buffer.from(PIXEL, "base64"),
        contentType: "image/png",
      });
    return route.continue();
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  await page.getByTestId("desc-edit").click();
  const ed = editor(page);
  await expect(ed).toBeVisible();
  await ed.click();
  await page.keyboard.type("/图片");
  await expect(page.getByTestId("slash-menu")).toBeVisible();
  // filechooser 事件在 click 的同步调用栈里发出 → **先注册监听再点**(Runner 首轮实锤:后注册必漏)
  const chooserPromise = page.waitForEvent("filechooser");
  await page.getByTestId("slash-item-image").click();
  const chooser = await chooserPromise;
  await chooser.setFiles({
    name: "e2e-pixel.png",
    mimeType: "image/png",
    buffer: Buffer.from(PIXEL, "base64"),
  });

  // 上传完成 → 光标处插 image 节点(A181:真节点才能 roundtrip);触发串 /图片 已被引擎删除
  const imgInEditor = ed.locator("img[alt='e2e-pixel.png']");
  await expect(imgInEditor).toHaveAttribute(
    "src",
    /\/api\/items\/[0-9a-f-]{36}\/attachments\/[0-9a-f-]{36}$/,
    { timeout: 20_000 },
  );
  await expect(ed).not.toContainText("/图片");

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  // 契约断言(五轮返工定版,A184):存储层契约 = 描述含规范 URL(roundtrip 已保证);
  // 渲染层 = img 可见且 src 不再是规范引用形态(两跳解析出的 presigned,bucket 路径里本就含 attachments,不可拿子串反推)
  await expect(
    preview.getByRole("img", { name: "e2e-pixel.png" }),
  ).toBeVisible();
  const img = preview.getByRole("img", { name: "e2e-pixel.png" });
  await expect(img).not.toHaveAttribute("src", /^\/api\/items\//);
});

// As-built(Runner 首轮实锤):后端内容校验(content-policy.attachmentImagePattern)只放行规范形态,
// 外链图片**写入即拒** → D4 降级分支无法经 API 造数据,由 vitest I3/I5 覆盖,不进 e2e。
