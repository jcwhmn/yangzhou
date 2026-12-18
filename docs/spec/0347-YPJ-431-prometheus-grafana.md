# Spec 0347 — YPJ-431 compose 加 Prometheus + Grafana 并导入现成看板

> 来源:YPJ-431(2026-12-10 用户拍板立票);依赖 YPJ-430(spec 0346:actuator + `/actuator/prometheus` 在 9090/9091/9092)。
> 端口与绑定方式**沿用 spec 0342 §4.6 定稿**(prometheus 宿主 9093、grafana 宿主 3030、全部 `127.0.0.1`),本 spec 不再开新决策。

## 0. 影响面清单

| 面 | 回答 |
|---|---|
| 入口 | 新增两个浏览器入口:`http://localhost:9093`(Prometheus UI)/`http://localhost:3030`(Grafana) |
| 数据面 | 零 schema、零迁移;新增两个 named volume(`prometheus_data` / `grafana_data`),`dev-infra.ps1 down` 不带 `-v` ⇒ 数据保留 |
| 既有服务 | rustfs 定义不动(同 compose 文件,同 project,`up -d` 幂等);`app-infra.ps1`(prod/dev/test 应用)完全不受影响 |
| 回退 | 删这两个 service + `infra/compose/prometheus.yml` + `grafana/` 目录 ⇒ 回现状;卷可 `docker volume rm` |
| 验证前提 | **430 的 actuator 必须在跑**(否则 targets 全 DOWN)。该前提写进票面验收 |

## 1. 需求

1. `infra/compose/docker-compose.yaml` 追加 `prometheus`(宿主 **9093**→容器 9090)与 `grafana`(宿主 **3030**→容器 3000),各带持久卷。
2. `infra/compose/prometheus.yml` 抓三个 actuator 端口(经 `host.docker.internal`,`metrics_path=/actuator/prometheus`),每 target 打 `env=prod|dev|test` 标签。
3. Grafana **预配 Prometheus 数据源**(provisioning,不手工点)+ 文件化看板:社区现成 **4701**(JVM)/ **11378**(Spring Boot),**不自造**。
4. `docs/agent/environment.md` 在「指标在哪看」节追加 prometheus/grafana 两行(427 已建节 / 430 已建子节,本票只追加)。
5. `script/dev-infra.ps1` 的 `up` 提示补 prometheus/grafana 地址(否则起完不知道去哪看)。

### 非目标

- 不做告警规则(Alertmanager)、不做长期存储、不改 actuator 侧任何配置(→ 430)。
- 不把 api 挤进 prometheus 的网络(spec 0342 §4.6 退路③已否)。
- 不自造看板、不改社区看板的查询语义(只允许改「数据源绑定」这一处机械替换,见 §3.3)。

## 2. 现状实锤(改前)

| 项 | 现状 |
|---|---|
| `infra/compose/docker-compose.yaml` | 只有 `rustfs` 一个 service + 两个卷;第 8 行注释「后续 redis/prometheus/grafana 按需加在下方」——**只有注释,无定义**(票面「预留位」即指此) |
| 抓取侧 | 无 prometheus.yml |
| 展示侧 | 无 grafana 目录/预配 |
| 端口 | 9093 / 3030 宿主空(spec 0342 §4.6 netstat 实测) |
| `dev-infra.ps1` | 只有 rustfs 的提示文案 |

## 3. 详细设计

### 3.1 compose 追加(两份服务)

```yaml
  prometheus:
    image: prom/prometheus:<pinned>
    container_name: prometheus
    restart: unless-stopped
    command: [--config.file=/etc/prometheus/prometheus.yml, --storage.tsdb.path=/prometheus, --storage.tsdb.retention.time=15d]
    ports: ["127.0.0.1:9093:9090"]      # spec 0342 §4.6:9093 是宿主,9090 是容器自己
    extra_hosts: [host.docker.internal:host-gateway]   # 0342 §4.6 退路①:先写死,抓不到再加也不迟
    volumes:
      - ./prometheus.yml:/etc/prometheus/prometheus.yml:ro
      - prometheus_data:/prometheus

  grafana:
    image: grafana/grafana:<pinned>
    container_name: grafana
    restart: unless-stopped
    environment:
      GF_SECURITY_ADMIN_PASSWORD: ${GRAFANA_ADMIN_PASSWORD:-admin}   # 只回环,默认值可接受
      GF_USERS_ALLOW_SIGN_UP: "false"
    ports: ["127.0.0.1:3030:3000"]
    volumes:
      - grafana_data:/var/lib/grafana
      - ./grafana/provisioning:/etc/grafana/provisioning:ro
      - ./grafana/dashboards:/var/lib/grafana/dashboards:ro
    depends_on: [prometheus]
```

卷:**named volume**(与 rustfs 一致),不绑宿主目录 —— 绑宿主路径会把路径写进 wiki/文档,换机器就坏。

### 3.2 `prometheus.yml`(三 target 一个 job)

```yaml
global: {scrape_interval: 15s}
scrape_configs:
  - job_name: yangzhou-api
    metrics_path: /actuator/prometheus          # 默认 /metrics,不改就全 404
    static_configs:
      - targets: ["host.docker.internal:9090"]
        labels: {env: prod}
      - targets: ["host.docker.internal:9091"]
        labels: {env: dev}
      - targets: ["host.docker.internal:9092"]
        labels: {env: test}
```

### 3.3 Grafana 预配(数据源 + 看板文件)

- `grafana/provisioning/datasources/prometheus.yml`:name `Prometheus`、`url: http://prometheus:9090`、`isDefault: true`(容器网络内按服务名解析,不走宿主)。
- `grafana/provisioning/dashboards/yangzhou.yml`:file provider,`path: /var/lib/grafana/dashboards`。
- `grafana/dashboards/{jvm-4701.json,spring-boot-11378.json}`:从 `https://grafana.com/api/dashboards/<id>/revisions/latest/download` 原样取。
- **唯一允许的机械改动**:导入版 JSON 里的 `__inputs` 数据源占位(`${DS_PROMETHEUS}` 之类)换成预配数据源名 `Prometheus`,并删 `__inputs` 段 —— 预配模式下没有「Import 对话框」可填。查询语义一字不改。

### 3.4 ⚠ 待实测前提(0342 §4.6 已列,票面验收项 5)

prometheus 容器经 `host.docker.internal:9090/9091/9092` 抓**只绑宿主 127.0.0.1** 的 actuator。Docker Desktop 的 vpnkit 通常能到宿主 loopback,但**必须实测 targets 全 UP**。抓不到时按 0342 §4.6 退路顺序:
① `extra_hosts: host.docker.internal:host-gateway`(本 spec 已写死,先占位);
② api 绑 `0.0.0.0` + 防火墙只放 docker 网段(不推荐);
③ 同 compose 网络(不推荐,与三 profile 冲突)。
②③ 都要改 **430** 的既定绑定口径 ⇒ 真触发就停下问用户,不自行改。

### 3.5 脚本与文档

- `dev-infra.ps1` `up` 成功提示追加两行:`prometheus http://localhost:9093` / `grafana http://localhost:3030`(admin/admin 或环境变量)。
- `environment.md` 在「指标在哪看」子节表格后追加:prometheus/grafana 地址、`docker compose -f infra/compose/docker-compose.yaml ps` 查状态、targets 页地址(`/targets`)、看板在哪(folder「yangzhou」)。

## 4. 验收标准

- [ ] `dev-infra.ps1 up` 后 `prometheus`/`grafana` 容器 running;`http://localhost:9093/targets` 三个 target 全 **UP**(前提:430 已落地并在三实例运行)
- [ ] datasource 免配置即可用(provisioning 生效,`/connections` 里 `Prometheus` 为默认)
- [ ] 两看板在 folder「yangzhou」下可见且有数据:请求 QPS、错误率、p95、Hikari 连接
- [ ] 现有 rustfs 不受影响(`docker compose ps` 三个容器同在;rustfs 9000/9001 仍可访问);`app-infra.ps1 status` 正常
- [ ] prometheus/grafana 宿主端口只回环(`netstat` 显示 `127.0.0.1:9093` / `127.0.0.1:3030`,不是 `0.0.0.0`)
- [ ] `docs/agent/environment.md` 补齐 prometheus/grafana 访问地址与状态命令

## 5. 开放决策

无。端口/绑定(spec 0342 §4.6 用户拍板)、看板选型(4701 + 11378,票面指定)、admin 默认密码(只回环)三项均已定。

## 6. As-built(实施后补)

(实施完成后回填)