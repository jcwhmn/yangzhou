# 0238 — YPJ-169 CI e2e 迁移 Playwright 官方 Docker 镜像

> 来源:YPJ-169 票面(2026-11-11 e2e CI 连续 7 红,全部红在 `playwright install --with-deps` 的 apt 系统依赖下载,runner 侧 DNS 间歇故障;三层加固仍没扛过)。预估 2h。

## 一、需求(范围)

e2e job 从 `ubuntu-latest` + `playwright install --with-deps`(运行时 apt 动态装系统依赖)迁到官方预装镜像 `container: mcr.microsoft.com/playwright:v1.65.0`(版本与 `web/package.json` 的 `@playwright/test` 1.65.0 对齐)。目标:**apt 下载类故障面整个消除**(浏览器+系统库镜像内置),装依赖步骤与重试 hack 清零。

验收(沿票面):

- e2e workflow 全绿
- 冒烟时长不显著劣化(代价:每 job 多拉 ~2GB 镜像,1-2 分钟,可接受)
- 装依赖相关 hack 清零(apt-mirrors.txt / Acquire::Retries / 3 次循环整步消失)

**非目标**:不动 playwright 版本(钉 1.65.0 不变;升版 = 包+浏览器同批的独立决策票,红线见 AGENTS.md 环境节);不动本地开发环境(本机现役配对 1.65.0 ↔ chromium 1254,浏览器缓存在盘);不动 `unit.yml` / `nightly.yml`;不动 e2e 其余步骤拓扑(起后端/bootstrap 探活分离/断言窗 15s/per-ref cancel,spec 0235 产物原样保留)。

## 二、详细设计

改动单文件 `.github/workflows/e2e.yml`:

| 位置 | 改法 |
|---|---|
| job 级 | 加 `container: { image: mcr.microsoft.com/playwright:v1.65.0 }`(裸版本 tag = 上游默认 OS 变体,少一处 OS 耦合) |
| 删步骤 | 「装 Playwright chromium(含系统依赖)」整步删(双源镜像行、Acquire::Retries、3 次循环重试全在该步内) |
| 保留 | postgres service(5432)、checkout / setup-java(temurin 25)/ setup-gradle / pnpm-action / setup-node(22,cache pnpm)、起后端、等就绪+bootstrap、`pnpm ci`、prettier check、`pnpm exec playwright test --grep @smoke`、失败留证据 |

关键实勘与依据:

1. **镜像 tag 存在性预检过**(C-169-1):`docker manifest inspect mcr.microsoft.com/playwright:v1.65.0` 0 退出(2026-12-04 实测)。
2. **service 容器 localhost 可达**:container job 下 GitHub 将 service 容器与 job 容器接入同一网络,官方文档容器 job 示例即用 `localhost:<port>` 访问 service——`application-test.yml` 的 `jdbc:postgresql://localhost:5432/yangzhou_test` 无需改动。
3. **浏览器解析路径**:镜像内置 `PLAYWRIGHT_BROWSERS_PATH=/ms-playwright` 且浏览器已装,`pnpm exec playwright test` 直接取用;版本对齐 = 镜像 v1.65.0 内置浏览器构建 = @playwright/test 1.65.0 期望(1.65.0 ↔ chromium 1254 配对实锤,台账 A80 / spec 0236 更正记录)。
4. **checkout / node / gradle 容器内可用**:Playwright 官方 GitHub Actions 文档即推荐 `container` + `actions/checkout@v4` + `actions/setup-node@v4` 组合;node 由 setup-node 显式钉 22,与其它 job 一致。

**否决的备选**:

- 继续加固 install 步(重试轮数/更多镜像源):治标不治本,11-11 当日三层加固仍红,故障面不消除。
- 自动 rerun 机器人 / self-hosted runner:票面已否决(掩盖问题 / 引入自维护负担)。
- `-noble` 显式 tag:裸 tag 已是默认变体,显式 OS tag 反而多一处随上游升级要维护的耦合。

**风险与回归面**:job 全体迁入容器是一次拓扑切换。风险点:①容器内 temurin JDK / gradle 下载路径(与宿主 job 等价,setup-java 容器内支持);②postgres localhost 可达性(官方文档口径,见实勘 2);③非 root 容器用户(pwuser)下 checkout/gradle 可用性(官方文档默认组合,PR 实跑实锤)。最终验证 = PR 触发的 e2e workflow 实跑。

## 三、手工测试用例

**免落档**(2026-11-22 例外:无任何 UI/行为变化的 CI 内部调整,PR 描述注明理由)。验证 = CI 实跑证据:

- C-169-1 预检:`docker manifest inspect mcr.microsoft.com/playwright:v1.65.0` 0 退出 —— **已过**(2026-12-04)
- C-169-2 PR 触发 e2e workflow 全绿;job 日志确认「装 Playwright chromium」步消失、无 apt hack 残留
- C-169-3 时长对照:迁移后 e2e job 总时长不显著劣化(镜像拉取 ≈ 换来的 install 步删除)

## As-built(2026-12-04→05,PR #341)

- 主改动与 ② 一致:`container: mcr.microsoft.com/playwright:v1.65.0` + 整步删装依赖;其余步骤原样。
- **四处 CI 实跑修正(容器拓扑首迁连环暴露,各首红实锤后才改)**:

  1. `${{ github.workspace }}` 在容器 job 解析为**宿主路径**(`/home/runner/work/...` 容器内不存在)→ 改 `$GITHUB_WORKSPACE`(首跑:api.log 不存在,bootRun 从未启动)。
  2. 容器无预装全局 gradle → 改仓库 wrapper `./gradlew`(二跑 `gradle: not found`);并发现 `backend/gradlew` 在 git index **无可执行位** → `update-index --chmod=+x`(三跑 `Permission denied`;宿主 runner 一直用预装 gradle,wrapper 从未被走过故从未暴露)。
  3. **② 实勘 2 被证伪**:容器 job 里 service 容器**不可达 localhost**(GitHub 文档容器 job 示例用的是 service 别名主机名)→ 后端步加 `SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/yangzhou_test` 覆盖(四跑 `Connection refused`;仅 CI 生效,本地 8082 test 容器不受影响)。
  4. **A86 root-cause(3/3 触发强制)随票修复**:auth N5 在 shell 未定型时 hover——AppNav 是 `next/dynamic ssr:false`(YPJ-52 防抖遗留),CI 慢时在 hover 后 ~100ms 才挂载,整页下推一个导航栏高,行脱离静止光标 → mouseleave 清掉 MUI enterDelay 定时器 → tooltip 永不挂载(trace 三帧实锤:导航栏消失→出现、cell 在光标下→脱离、网络/console 全静默)。修法:N5 hover 前先等 `link「成员」` 可见(= me.admin 门 → 导航栏已挂载 → 布局已定型)。与容器迁移无关(host 拓扑同红),本地快所以从不复现。

- C-169-3 时长对照:宿主 4m24s(PR #340 绿 run 47349649813)→ 容器 **5m15s**(run 47366496858),+51s ≈ +19%,含首次 gradle wrapper 发行包拉取(后续走缓存应收窄);票面已预评「可接受」。装依赖 apt 步及其重试 hack 全部消失。
- C-169-2:e2e workflow 全绿(9 passed 0 failed,含 A86 修复后 N5 过)。
