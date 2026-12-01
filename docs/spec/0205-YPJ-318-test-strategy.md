# Spec 0205 — YPJ-318 测试策略升级(策略 + 拆票;父票)

> 票:YPJ-318(task,1d,V33)。来源:用户日记 2026-11-28。父票只做策略 + 拆票,**不写测试代码**;实现走 8 张子票(一子票一分支一 PR)。
> 纯文档票:零后端/前端代码改动、零迁移、零 API 变更(覆盖率工具与 CI 由子票落地)。

## ① 需求(范围/非目标)

### 现状(2026-12-02 实测基线)

- 测试规模:后端单测 565(domain 15 / api 524 / cli 26),api 集成 375,Playwright e2e 156 例 / 34 文件;单测:e2e = **3.6:1**。
- 工具缺口:后端无覆盖率插件(jacoco/kover 均未接);`web/package.json` 无 test runner,前端单测为 0。
- 单测覆盖率基线(临时挂 jacoco 0.8.14 实测,单测口径,已还原):

| 范围 | LINE | BRANCH |
|---|---|---|
| `api/business` 业务逻辑类(Service/Calculator/Engine/Parser/Mapper;排除 Controller 与基础设施) | **67.0%**(3106/4633) | 50.1%(1765/3524) |
| `domain` 引擎(MatchingEngine) | **100%**(26/26) | 100% |
| `api` 全模块(含 Controller/基础设施) | 57.7% | 49.8% |

- 缺口前 6(未覆盖行):metrics 290、itemgroup 328、github 287、item 178、project 128、time 76,其余切片合计 ~200。到 LINE 95% 需再覆盖 **+1297 行**(约 250–350 个单测)。

### 目标

1. 后端业务逻辑单测 **LINE ≥95%**,CI 门禁红(jacoco)。
2. 集成测试**不再扩**;新增集成的准入判据写死到 `docs/agent/testing.md`。
3. 前端引入单测体系(vitest)并接入 CI,**覆盖 lib / hooks / components 业务逻辑**。
4. 单元测试 : Playwright 用例 ≥ **8:1**;按用例数计,脚本落仓,CI 执行。
5. 子票清单立齐(8 张,各带预估、挂 V33、父票 = YPJ-318)。

### 非目标

- 本票不写测试代码、不改 build/CI 配置(全部走子票)。
- 不动 Playwright 体系(日记明确「很好,要保持」)。
- 不设分支覆盖率门禁(只作为报告指标)。

### 语义读法(含糊处,请人复核)

- 票面「覆盖率 >95%」读作 **LINE ≥95%**(非「行+分支各 95%」)。
- 票面「全部分支有测试」读作**业务分支必须有测试**,不读作分支覆盖率 100%(防御性 null/边界分支成本远高于收益)。
- 门禁范围读作**业务逻辑类**,不含 Controller(契约层归集成测试)与基础设施类(归集成/人工)。

## ② 详细设计

### 策略(最终写入 `docs/agent/testing.md`)

- **工具**:jacoco(Gradle 9.6 + Kotlin 2.3 已实测可用);否决 kover(Kotlin 版本耦合、本仓无既有配置、收益不抵迁移风险)。
- **口径**:LINE ≥95%,范围 = `domain` 引擎 + `api/business` 的 Service/Calculator/Engine/Parser 等业务类;排除 `*Controller`、`*Storage`、`*Filter`、`SecurityConfig`、`*Config`。
- **门禁形态**:先报告态(S1)→ 补齐(S2–S4)→ 硬门禁(S5)。避免「门禁当天全红」。
- **集成测试准入判据**(只收紧不追溯既有 375 例):
  - 收:(a) HTTP 契约/参数校验/错误映射;(b) repository 自定义 SQL / 约束 / 锁 / 迁移;(c) 跨模块关键路径主链一条。
  - 拒:纯 service 分支/校验/状态迁移(归单测);「全链路安全感」重复覆盖。
- **比例门禁**:单元测试用例数(后端 gradle XML + 前端 vitest JSON):Playwright `test()` 数 ≥ 8:1;集成测试不计入分子。脚本落仓,CI 执行。
- **前端**:vitest + jsdom + @testing-library/react;`web/` 下 `npm test`;新 CI job 与 e2e 并列。

### 子票清单(8 张)

| # | 子票 | 范围 | 预估 | 验收 |
|---|---|---|---|---|
| S1(YPJ-332) | jacoco 接入 + 覆盖率基线盘点(报告态) | 4 模块接 jacoco;CI 生成/上传报告;盘点表落 `docs/planning/` | 0.5d | `gradle test` 产出 XML;报告可下载;基线数字与 spec 0205 一致 |
| S2(YPJ-333) | 后端单测补齐 A | metrics + ExcelExport + github(~630 行缺口) | 2d | 该三切片 LINE ≥95%,测试可单跑 |
| S3(YPJ-334) | 后端单测补齐 B | itemgroup(~330 行 / 425 分支) | 2d | itemgroup LINE ≥95% |
| S4(YPJ-335) | 后端单测补齐 C | item + project + time + 其余(~570 行) | 2d | 上述切片 LINE ≥95%;整体业务类达标 |
| S5(YPJ-336) | 覆盖率门禁落地 | jacoco check 进 CI,阈值 95%,范围按策略 | 0.5d | 故意漏测即 CI 红;正常 PR 绿 |
| S6(YPJ-337) | 前端 vitest 接入 + lib 首批 | vitest/jsdom/RTL;lib 纯逻辑单测;CI job | 1.5d | `npm test` 绿;CI 绿;lib 覆盖率报告 |
| S7(YPJ-338) | 前端单测铺开 | hooks + components 行为 | 2d | 前端业务逻辑有单测;不依赖网络/真实后端 |
| S8(YPJ-339) | 比例门禁脚本 | 计数脚本 + CI 卡 8:1 | 0.5d | 本地/CI 均可算;阈值可调 |

依赖:S1 → S2/S3/S4(可并行)→ S5;S6 → S7 → S8。

## ③ 手工测试用例(纯文档票,免 dev 环境)

- [ ] `docs/agent/testing.md` 含:覆盖率门禁口径、集成准入判据、前端单测、比例门禁 四节。
- [x] YPJ-318 下存在 8 张子票(YPJ-332~339),各带预估、父票指向 318、挂 V33。
- [ ] spec 0205 合入 main。

## 验收标准(票面)

- [x] 策略写入 `docs/agent/testing.md`(覆盖率门禁数值、新增集成测试准入判据)
- [ ] 后端覆盖率门禁落地,CI 执行 → S1/S5
- [ ] 前端单测 runner 选型并接入 CI → S6
- [x] 子票清单立齐(覆盖率盘点 / 门禁 / 前端 runner / 首批前端单测),各带预估
