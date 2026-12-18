# Spec 0330 — YPJ-559 WIP 修正:父票 move 直进 + In Review 豁免

## 目的与范围
人 WIP 守卫(`ItemService.move` 进 ACTIVE 型状态时,`PERSON_WIP_LIMIT=2`)两处口径修正(用户 2026-12-17 拍板):
1. **父票直进**:被移动的目标票本身是伞票(有未删子票)→ 跳过人 WIP 检查(父票无实现成本;计数侧排除是 YPJ-525 已做,本票补目标侧)。
2. **In Review 豁免**:In Review 列的票不计入 WIP;进入 In Review 也不占额度。理由:已建 PR 待合,占 review/CI 通道非开发带宽;QA 打回回 In Progress/QA 自动恢复计数,自洽。

不改:列级 wipLimit 检查、终态子树处置、其余 move 语义。

## 术语
- 伞票:`itemRepo.existsByParentObjectIdAndDeletedAtIsNull(it.objectId)` == true(与 YPJ-525 同判据,单源)。
- In Review:本项目三态工作流固定列名 `In Review`(statusType ACTIVE, position 4)。

## 数据语义
无 schema 变更;`PERSON_WIP_LIMIT=2` 不变。

## 分支真值表
| 手里在飞票(非父票口径) | move 目标 | 结果 |
| --- | --- | --- |
| 2 张(In Progress/QA/Manual Test) | 普通票 → In Progress | 409 拒(现状不变) |
| 2 张(其中 1 张在 In Review) | 普通票 → In Progress | 放行(计数只算 1) |
| 2 张 | 父票 → In Progress | 放行(跳过检查) |
| 0–1 张 | 任意 ACTIVE 列 | 放行(现状不变) |
| 2 张 | 普通票 → QA/Manual Test | 409 拒(现状不变;QA 串行另由列规则) |

实现定位:`ItemService.move` 人 WIP 段——计数过滤追加「status name != In Review」;检查前置追加「目标票是伞票 → 跳过」。

## 验收标准
见票面验证清单(单测三分支 + 集成)。

## 开放决策清单
- 「In Review」按列名硬编码判(列名本项目固定);将来列名可配置化另票。
