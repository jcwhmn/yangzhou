# 手工测试用例(每票一文件)

> **规矩(AGENTS.md 同款)**:除一眼可见的冒烟验证,每个任务(票)的手工测试用例必须落档并维护——开工时立文件,交付用户时给勾选清单,验收时逐条勾,As-built 时同步结果。历史用例不删,留作回归参考。
>
> **环境**:dev 3001(手工 UI 专用,准真实数据,**禁止自动清库/自动化测试指 dev**)。镜像落后先 `D:/code/mianyang/flow-engine/script/app-infra.ps1 rebuild dev`。
> **标记**:`[ ]` 未验 / `[x]` 过 / `[!]` 红未解(红例必须记台账)。
> **注意**:验收前确认 dev 容器跑的是含目标票代码的镜像(`docker inspect yz-dev-web-1 --format {{.Image}}` 对比 `docker images` 最新 sha;2026-11-20 曾实锤容器跑旧镜像导致用户看到旧版行为)。

## 落档方式

每票一个文件,命名 `<落档日 YYYY-MM-DD>-<票号>.md`(YPJ-364 起)。文件头四行:

```yaml
---
item: YPJ-364
spec: 0235        # 无 spec 可省
date: 2026-12-04  # 落档日,决定查看器里的排列顺序
tags: [前端, e2e] # 缺省按关键词自动推断,可手工覆盖
---
```

正文 `# 标题` 起,子节用 `##`。**只追加自己的文件**,永远不改别人的文件 —— 这是换掉单总档的全部理由。

## 当一整份看

```bash
node scripts/manual-cases.mjs        # 生成两份产物(均不入库)
```

- `docs/testing/manual-cases.build.md` —— 按日期拼接 + 顶部按 tag 分组的目录
- `docs/testing/manual-cases.build.html` —— 单文件静态查看器:左栏搜索 / tag 过滤 / 票号列表,点击跳到对应段落。双击即开,零依赖零服务

单票快查不必生成,直接读文件即可。