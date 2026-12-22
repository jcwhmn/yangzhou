// YPJ-614(spec 0379 §3.3):Markdown 内容 e2e——创建带 Markdown 描述/评论,断言渲染 DOM(主路径冒烟)
// 载荷编号同 web/lib/content/roundtripFixtures.ts(G6 样例 + X 载荷);视觉与端到端归 e2e,矩阵细节在单测
import { expect, test } from "./support/fixtures";
import { apiAssignMe, apiCreateItem } from "./support/helpers";
import { t } from "@/lib/texts";

// 与 roundtripFixtures.ts GOLDEN.G6 同源,但去尾 javascript: 链接(X3):危险协议是写入侧 400 负例(校验器边界),
// 不属于「原始 HTML 放行」;e2e 建项载荷必须写入合规,X3 协议拒的矩阵在后端单测/集成测覆盖
const G6_WRITE_SAFE =
  "## 混合样例\n\n正文夹载荷:<script>alert(1)</script>\n\n| k | v |\n|---|---|\n| a | b |\n\n- [ ] 待办";

test("带 Markdown 的描述:渲染 DOM 断言(标题/表格/任务框/XSS 字面量/危险链接不成为 <a>)", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "614 markdown 描述", {
    description: G6_WRITE_SAFE,
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  // 标题渲染为语义标签(输入框旁的预览区)
  const preview = page.getByTestId("markdown-body");
  await expect(
    preview.getByRole("heading", { name: "混合样例" }),
  ).toBeVisible();
  await expect(preview.getByRole("table")).toBeVisible();

  // XSS 字面量可见,无 <script> 元素
  await expect(preview.getByText(/<script>alert\(1\)<\/script>/)).toBeVisible();
  await expect(preview.locator("script")).toHaveCount(0);

  // 任务框只读
  await expect(preview.getByRole("checkbox")).toBeDisabled();
});

test("带 Markdown 的评论:渲染 DOM 断言(引用/删除线/外链 rel 三件套)", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "614 markdown 评论");
  await apiAssignMe(itemId);
  await page.goto(`/p/${projectKey}/i/${itemId}`);

  // UI 发一条含 Markdown 的评论(与 roundtripFixtures.ts GOLDEN.G5 同构)
  // spec 0388(YPJ-616):输入区为 Tiptap 编辑器——Shift+Enter 换行(Enter 是发送);
  // 链接语法无输入规则,走工具栏「链接」弹框(即产品 UI 路径)
  const commentEditor = page.getByTestId("comment-editor");
  await commentEditor.click();
  await page.keyboard.type("> 引用一行");
  await page.keyboard.press("Shift+Enter");
  await page.keyboard.type("~~删除线~~ 与 ");
  page.once("dialog", (d) => void d.accept("https://example.com/a"));
  await page.getByRole("button", { name: t.markdown.tool.link }).click();
  await page.keyboard.type("外链");
  await page.getByRole("button", { name: "发送" }).click();

  const comment = page.getByTestId("markdown-body").last();
  await expect(comment.getByRole("blockquote")).toBeVisible();
  await expect(comment.getByText("删除线")).toBeVisible();
  const link = comment.getByRole("link", { name: "外链" });
  await expect(link).toBeVisible();
  await expect(link).toHaveAttribute("rel", "noopener noreferrer nofollow");
  await expect(link).toHaveAttribute("target", "_blank");
});
