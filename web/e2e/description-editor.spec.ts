// YPJ-615(spec 0385 §4.2):描述混合编辑器 e2e——编辑/保存 DOM 断言、工具栏、取消回滚。
// 单测覆盖命令与序列化语义(lib/content/descriptionEditor.test.ts);此处只走用户主路径。
import { expect, test } from "./support/fixtures";
import { apiCreateItem } from "./support/helpers";

// 评论编辑器(YPJ-616)也挂 ProseMirror,须圈定描述编辑器自身 class(A157 同类失配)
const editor = (page: import("@playwright/test").Page) =>
  page.locator(".ProseMirror.yz-desc-editor");

test("描述编辑→保存:只读区渲染语义标签,刷新后仍在", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "615 描述编辑保存", {
    description: "旧正文",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await expect(page.getByTestId("markdown-body").first()).toContainText(
    "旧正文",
  );

  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();
  await page.keyboard.press("ControlOrMeta+a");
  // 真键盘路径:快捷输入 `## ` 走输入规则(P5:insertContent 不触发)
  await page.keyboard.type("## 新标题");
  await page.keyboard.press("Enter");
  await page.keyboard.type("改后正文");
  await page.getByRole("button", { name: "保存", exact: true }).first().click();

  const preview = page.getByTestId("markdown-body").first();
  await expect(preview.getByRole("heading", { name: "新标题" })).toBeVisible();
  await expect(preview).toContainText("改后正文");
  await expect(editor(page)).toHaveCount(0); // 保存成功即退出编辑

  await page.reload();
  await expect(
    page.getByTestId("markdown-body").first().getByRole("heading", {
      name: "新标题",
    }),
  ).toBeVisible();
});

test("工具栏插入表格→保存:只读区出现表格", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "615 描述表格", {
    description: "正文",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await page.getByRole("button", { name: "表格" }).click();
  await expect(editor(page).locator("table")).toHaveCount(1);
  await page.getByRole("button", { name: "保存", exact: true }).first().click();

  await expect(
    page.getByTestId("markdown-body").first().getByRole("table"),
  ).toBeVisible();
});

test("取消:改后取消→确认丢弃→恢复原文", async ({ page, projectKey }) => {
  const itemId = await apiCreateItem(projectKey, "615 描述取消", {
    description: "原文",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await editor(page).click();
  await page.keyboard.type("被丢弃");

  page.once("dialog", (d) => void d.accept());
  await page.getByRole("button", { name: "取消", exact: true }).click();

  const preview = page.getByTestId("markdown-body").first();
  await expect(preview).toContainText("原文");
  await expect(preview).not.toContainText("被丢弃");
  await page.reload();
  await expect(page.getByTestId("markdown-body").first()).toContainText("原文");
});
test("粘贴 HTML:h4 封顶 h3、粗体/列表保留、脚本与图片被剥离", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "615 描述粘贴", {
    description: "",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();
  await page.evaluate(() => {
    const dt = new DataTransfer();
    dt.setData(
      "text/html",
      '<h4>四级</h4><p style="color:red"><b>粗</b>正文</p><ul><li>项</li></ul><script>alert(1)</script><img src="x" onerror="alert(1)">',
    );
    document.querySelector(".ProseMirror.yz-desc-editor")!.dispatchEvent(
      new ClipboardEvent("paste", {
        clipboardData: dt,
        bubbles: true,
        cancelable: true,
      }),
    );
  });

  await expect(editor(page).getByRole("heading", { name: "四级" })).toHaveCount(
    1,
  );
  expect(
    await editor(page)
      .getByRole("heading", { name: "四级" })
      .evaluate((el) => el.tagName),
  ).toBe("H3");
  await expect(editor(page).locator("strong")).toHaveText("粗");
  await expect(editor(page).locator("li")).toHaveCount(1);
  await expect(editor(page).locator("script, img")).toHaveCount(0);

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  await expect(
    page.getByTestId("markdown-body").first().getByRole("heading", {
      name: "四级",
    }),
  ).toBeVisible();
});

test("表格浮动控件:插入行/右移列后可保存,列序写进描述", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "615 表格控件", {
    description: "| 列A | 列B |\n| --- | --- |\n| 1 | 2 |",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page).locator("table")).toHaveCount(1);

  const rows = editor(page).locator("table tr");
  const before = await rows.count();
  // 光标放进数据格 → 浮动控件出现
  await editor(page).locator("td").first().click();
  await expect(page.getByRole("toolbar", { name: "表格操作" })).toBeVisible();
  await page.getByRole("button", { name: "下方插入行" }).click();
  await expect(rows).toHaveCount(before + 1);

  await editor(page).locator("td").first().click();
  await page.getByRole("button", { name: "右移列" }).click();
  await page.getByRole("button", { name: "保存", exact: true }).first().click();

  // 只读渲染区:表头首列变 列B(列序已写入 Markdown)
  const preview = page.getByTestId("markdown-body").first();
  await expect(preview.locator("th").first()).toHaveText("列B");
});

// YPJ-643(spec 0389):只有纯文本的剪贴板(Obsidian「复制为纯文本」/终端/代码编辑器)。
test("Markdown 纯文本粘贴→结构化;普通句子不被解析", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "643 Markdown 粘贴", {
    description: "",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();

  const pastePlain = (text: string) =>
    page.evaluate((payload) => {
      const dt = new DataTransfer();
      dt.setData("text/plain", payload);
      document.querySelector(".ProseMirror")!.dispatchEvent(
        new ClipboardEvent("paste", {
          clipboardData: dt,
          bubbles: true,
          cancelable: true,
        }),
      );
    }, text);

  await pastePlain("## 粘贴标题\n\n- 甲\n- 乙");
  await expect(editor(page).locator("h2")).toHaveText("粘贴标题");
  await expect(editor(page).locator("li")).toHaveCount(2);

  await pastePlain("价格 #1 元\n长度 1.5 米");
  await expect(editor(page)).toContainText("价格 #1 元");
  await expect(editor(page).locator("li")).toHaveCount(2); // 未被解析成列表

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  await expect(
    preview.getByRole("heading", { name: "粘贴标题" }),
  ).toBeVisible();
  await expect(preview.locator("li")).toHaveCount(2);
});

// YPJ-642(spec 0387):`- [ ] ` 是最自然写法,但 `- ` 先把段落变 listItem → 内置任务规则包不进去。
test("任务列表快捷输入:- [ ] 键入成任务列表,a11y 文案中文,保存后只读区有勾选框", async ({
  page,
  projectKey,
}) => {
  const itemId = await apiCreateItem(projectKey, "642 任务列表", {
    description: "",
  });
  await page.goto(`/p/${projectKey}/i/${itemId}`);
  await page.getByTestId("desc-edit").click();
  await expect(editor(page)).toBeVisible();
  await editor(page).click();
  await page.keyboard.type("- [ ] 甲");

  await expect(editor(page).locator("ul[data-type='taskList']")).toHaveCount(1);
  const box = editor(page).locator("input[type='checkbox']").first();
  await expect(box).toHaveCount(1);
  await expect(box).not.toHaveAttribute("aria-label", /Task item/);
  await expect(box).toHaveAttribute("aria-label", /甲/);

  await page.getByRole("button", { name: "保存", exact: true }).first().click();
  const preview = page.getByTestId("markdown-body").first();
  await expect(preview.locator("input[type='checkbox']")).toHaveCount(1);
  await expect(preview).toContainText("甲");
});
