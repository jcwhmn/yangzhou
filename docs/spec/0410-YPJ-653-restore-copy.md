# 0410 —— YPJ-653 描述历史「恢复此版本」入口与文案修正(SRS)

> 票:YPJ-653(V44 流程管理)· 作者:老大 · 2026-12-26 · 用户 2026-12-24 截图反馈
> 前序:spec 0402(YPJ-634)实现描述历史 diff + 恢复;本次**只改入口可见性与文案**,不动恢复机制。

## 1. 目的与范围

- **做**:①恢复按钮**只在展开 diff 后**显示(折叠态不出);②文案「恢复此版本」→「回到这次修改之前」,confirm 同步;③文案外置到 `web/lib/texts.ts`(现为组件内联)。
- **不做**:恢复机制(仍用活动条 `oldValue` 走正常 `PATCH /items/{id}` description,后端自然落一条新 `description_changed`,链式可逆);权限/校验/错误提示;diff 渲染算法。

## 2. 术语(为什么改文案)

- **该条记录的 oldValue** = 这一次修改**之前**的描述内容。恢复它 = 撤销这一次修改。
- 旧文案「恢复此版本」容易被读成「恢复成这条记录里的版本(= newValue)」,与实现相反 → 歧义来源。
- 新文案「回到这次修改之前」与实现同向,不含"版本"字样(活动流里没有版本概念,只有前后值)。

## 3. 分支真值表

| # | 状态 | 期望 |
|---|---|---|
| 1 | 折叠(默认) | 只见「描述已修改(+N −M 行) ▸」,**无按钮** |
| 2 | 展开 | diff 区 + 「回到这次修改之前」按钮 |
| 3 | 点按钮 | confirm(`回到这次修改之前?当前未保存的描述编辑将被覆盖`)→ PATCH `oldValue` |
| 4 | 取消 | 不发请求 |
| 5 | 请求 in-flight | 按钮「恢复中…」+ disabled |
| 6 | 失败 | 原地红字「恢复失败,请重试」,不回滚本地值 |
| 7 | oldValue 为空串/null | 展开显示「(此版本之前为空)」,按钮仍在(恢复=清空描述) |

## 4. 影响面

```
web/app/p/[key]/i/[itemId]/components/activity/DescriptionDiff.tsx   按钮移入展开块 + 用 texts
web/lib/texts.ts                                                     新增 3 条文案(button/confirm/busy)
web/app/p/[key]/i/[itemId]/components/activity/DescriptionDiff.test.tsx  折叠态无按钮 + 文案断言
web/e2e/description-history.spec.ts                                  先展开再点,按新按钮名
(后端零改动)
```

## 5. 验收标准

- [ ] 折叠态查询不到恢复按钮;展开后出现
- [ ] 按钮名「回到这次修改之前」,confirm 文案同步
- [ ] 恢复后描述 = 该条 `oldValue`(既有 DD 系列单测保)
- [ ] `tsc` / `vitest` / `format` / `ratio` / visual-lint 绿;e2e 归 QA

## 6. 开放决策(已定)

- 用户 2026-12-24 口头拍板:改文案 + 折叠态不出按钮(两项都做)。无遗留决策。