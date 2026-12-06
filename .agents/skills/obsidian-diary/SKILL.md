---
name: obsidian-diary
description: "处理 Obsidian 日记。扫 D:/obsidian/projects/yangzhou/thoughts/ 最近未 processed 日记条目，逐条分析（查码实锤/建票/关联），按行回写 ==🔴YZ said: …== 前缀，并更新 frontmatter 的 processed/summary 字段。当用户说「处理日记」「读日记」「日记驱动」「obsidian 日记」「扫日记」时使用。"
---

# Obsidian Diary 处理

把 Obsidian 日记里的想法/需求/变更，逐条变成可执行的 ticket 或结论，并回写到日记本身。

## 触发

- 「处理 Obsidian 日记」「扫一下最近的日记」
- 「日记驱动工作流」「读日记→出待办→回写」

## 输入位置

- 日记目录：`D:/obsidian/projects/yangzhou/thoughts/`
- 单篇日记：`YYYY-MM-DD.md`，frontmatter 形如：

```
---
summary: "..."
processed: false
---
```

## 处理流程

1. **扫描**
   列出目录下所有 `*.md`，读 frontmatter。
   取出 `processed: false`（或缺失）的日记，按文件名日期升序。

2. **逐条分析**（每篇内每个 `-` 条目）
   对每条需求/想法：
   - **查码实锤**：在 `D:/code/yangzhou` 里 grep 相关实现，确认是否已存在/已处理。
   - **建票**：需要落地的，用 `yz` 建 item 或归入现有 item（见下）。
   - **关联**：找出相关 ADR/spec/已有 ticket 编号并标注。
   - 判定结论：`已做` / `待做` / `不做` / `待确认`。

3. **回写日记**（原地编辑该篇）
   - 在对应条目前加标记行，格式：
     `==🔴YZ said: <结论> <ticket 编号或 spec 链接>==`
   - 若确认为本次已处理，采用：
     `==🔴YZ said: created item YPJ-XXX.==` 或
     `==🔴YZ said: 已查实(spec ...) ...==`
   - 保留原有中文内容，不删不改语义，只在行下追加标记。

4. **更新 frontmatter**
   - 处理完整篇后：`processed: true`
   - `summary` 改为「N 条：X 已做 / Y 待做 / Z 待确认」的简明中文摘要。
   - 若一篇只处理了一部分，保持 `processed: false`，summary 注明进度。

5. **建票/推进**（与 yangzhou 技能协作）
   ```
   C:/Users/Administrator/bin/yz.cmd items create YPJ <标题> --desc "..." --estimate 2h
   C:/Users/Administrator/bin/yz.cmd items move <票号> "To Do"
   ```
   建票后回到日记补 `==🔴YZ said: created item <票号>.==`

## 工具

- `scripts/scan_diary.py`：扫描 `thoughts/` 下未处理日记，输出文件名+summary。

```bash
python .agents/skills/obsidian-diary/scripts/scan_diary.py
```

## 判定规则

- 能在代码/文档里查到完成证据 → `已做`，并在标记里附路径。
- 日记明说要做、代码里没有 → `待做`，建 ticket。
- 与其他日记/ADR 冲突或语义含糊 → `待确认`，写清冲突点，不擅自建票。
- 重复条目合并到同一 ticket，标注「同 <票号>」。

## 输出格式

处理结束向用户汇报：

```
处理 N 篇（M 条）：
- 已做：…
- 待做：…（YPJ-XXX）
- 待确认：…
```

## 注意

- 只扫描 `thoughts/`，不要动 `_archive-*`、`CONTEXT.md` 等索引文件。
- 回写只加标记行，不覆盖用户原文。
- 建票前先 `items list` 查重，避免重复票。