# 0384 — YPJ-641:代码块视觉(底色/边框/圆角)与正文区分

> 票:YPJ-641(V41 Markdown 内容能力,预估 3h)。来源:YPJ-626 抽样的存量观感问题——代码块只有等宽字体,与正文段落视觉区分弱。非缺陷,纯视觉。

## 0. 影响面清单

| 位置 | 改动 |
|---|---|
| `web/components/MarkdownBody.tsx` | `Pre` 由裸 `<pre style>` 改为 MUI `Box component="pre"`:底色 `action.hover`、`1px solid divider` 边框、`borderRadius: 1`、内边距 `p: 1.5`(右 12 = 复制按钮位),`overflowX: auto` 不变 |
| 同上 | `& code` 子选择器:`bgcolor: transparent`、`p: 0`、`borderRadius: 0` — 块内 code 不再叠行内底色/内边距(避免双底色与 3.5px 缩进) |
| `web/components/MarkdownBody.test.tsx` | 新增 M8b:块 `pre` 有底色/1px 实线边框/圆角,块内 `code` 底色为透明 |
| 行内 `code` | **不动**(已有 `action.hover` 底色 + `px: 0.5` + `borderRadius: 0.5`) |

范围外(票面边界):复制按钮位置与横滚行为保持现状;无新增依赖、无新增样式文件。

## 1. 设计取舍

- **只用主题令牌**(`action.hover`/`divider`),无裸色值 —— `visual-lint` 通过。
- 受控复用:代码块与行内代码同底色令牌,靠**边框 + 内边距**做层次区分,不引入第二套灰阶。
- 块内 `code` 清零是必须的:react-markdown 输出 `<pre><code>`,原实现给 `code` 加的 `action.hover` 会与 `pre` 同色叠加且带来 3.5px 缩进 → 靠 `"& code"` 一处清零。

## 2. 实证(2026-12-22,真机 dev-next @3012 指向 8080 生产库只读;证据票 YPJ-499 描述含 fenced 代码块)

| 项 | 改动前 | 改动后 |
|---|---|---|
| `pre` background | `rgba(0, 0, 0, 0)` | `rgba(0, 0, 0, 0.04)`(action.hover) |
| `pre` border | `0px none` | `1px solid`(divider) |
| `pre` radius | `0px` | `8px` |
| `pre` padding | 仅右 96px | `10.5px 84px 10.5px 10.5px` |
| 块内 `code` background | `rgba(0, 0, 0, 0.04)`(双底色) | `rgba(0, 0, 0, 0)`(透明) |
| 行内 `code` background/padding | `rgba(0,0,0,0.04)` / 3.5px | 不变(同上) |

- **对比度实测**:块底色 #F5F5F5 上正文 `rgb(28, 27, 31)` → **15.71 : 1**(WCAG AA 需 4.5:1,AAA 7:1 亦过)。
- 截图:`docs/spec/assets/0384-codeblock-before.png` / `-after.png`(证据票 YPJ-499 描述区,同区域同缩放)。

## 3. 验收对照

- [x] 代码块/行内代码在浅色主题下与正文可辨:底色 `rgba(0,0,0,0.04)` + 1px divider 边框 + 8px 圆角(见上表与截图)
- [x] 对比度达 WCAG AA:实测 15.71:1
- [x] 既有 MarkdownBody 用例回归绿:15 例全绿(含新增 M8b);全量 vitest 与构建见票面验证清单
- [x] 视觉快照存 spec:两张 PNG 入 `docs/spec/assets/`

## 4. 开放项

- 深色主题未取样(本机无深色主题入口场景);令牌走主题,`action.hover`/`divider` 在深色下同样有定义,预期一致,归手测覆盖。
- 复制按钮与块底色的层叠顺序未改(按钮仍浮于 `pre` 上方右上角)。