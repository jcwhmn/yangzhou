---
name: wakeup
description: 唤醒空闲 agent 并按取活扫描自动干活。当用户说「唤醒」「wake」「看看有没有活」,或由 judge notify-wake 自动唤醒(pi --print 注入唤醒语;MIANYANG-77 起取代 wake-watcher)时使用。执行 D:/code/mianyang/tools/next-work.mjs 扫描,按结果自动收尾(PR 合并收口/修 CI 红/解冲突)或取票开工。
---

# wakeup · 唤醒后自动取活

被唤醒 = 有一回合自主工作时间。目标:扫到的活全部处理完,绿点收口,不留悬空状态。

## 0. 身份

- 唤醒语里有 agent 名(老大/老二)→ 以它为准;没有 → 问一句或看 `.scratch/handoff/CURRENT-<名>.md` 是否存在。
- 一切扫描用 `node D:/code/mianyang/tools/next-work.mjs --as <自己>`;唤醒语里附带的清单可能已陈旧,**以重扫结果为准**。

## 1. 扫描 → 分类处置(每类都是既定动作,不重新发明)

按 next-work 输出的类型,优先级从上到下(**先收尾,后开新票**):

| 类型 | 动作 |
|---|---|
| ci-red | `gh run view --log-failed` 定位 → 修 → 本地复验 → 推**同分支**,票留 In Review |
| pr-conflict | `git worktree add`(或复用)`yangzhou-<票号>` → `merge origin/main` → 解冲突 → **重跑受影响验证**(合并不是零风险)→ push → 回读 ls-remote == HEAD |
| pr-merged(票 In Review 但 PR 已合) | **收口回合**:本地 main 拉取(checkout 在分支则 fetch main:main 或切回)→ 远程分支删(合并自动化已删则跳过)→ 票 move Done → 父票核对(workflow §10)→ worktree 回收(分支保留)→ handoff 更新 |
| mine-todo | 六步硬门取票:看票(sprint 归属)→ 指派已对 → `yz items branch` → **spec 先行**(0391 起号用 `node D:/code/mianyang/tools/spec-next.mjs`)→ 实现+验证绿 → push → 票面 `## 验证清单` → move QA |
| failed-check / failed-QA | 票搬回 In Progress 置顶返工;先读 troubleshooting/台账再动手 |
| manual-passed(agent 代手测) | 验收纪律三条:单发「通过」comment(REST `--data-binary`,token 取 `~/.yangzhou/sessions/localhost-8080.json`)→ 完整结果另发 → assign 回原开发者 → 建 PR |
| proposal | **不擅自开工**;列编号+一句话给用户,继续往下扫 |

一次只开一张新票(WIP 上限);收尾类可连续做。

## 2. 收口纪律

- 每个绿点(commit+push 回读一致 / PR CI 绿 / 票 Done)就地更新 `.scratch/handoff/CURRENT-<自己>.md`,再继续下一项。
- **停手判据(workflow §11.2)**:三表无红 + 1–4 源空 + 5/6 源提案已呈报 + 7 源(维护)已尽 + handoff 已写。全满才停;等待人工不算停手理由。
- 禁区(必留给人):迁移应用/发布/删数据/合并 PR/改流程真相源;要拍板的事走票面 comment + 汇报里显著标注。

## 3. 汇报格式

一句话现场 → 处置表(票/动作/结果)→ 待拍板清单 → 未检查项。不改流程真相源;实锤坑写 handoff,不写进 skill(规则只在 workflow)。
