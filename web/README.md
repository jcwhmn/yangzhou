# yangzhou web

Next.js + MUI + TypeScript,OpenAPI 契约的瘦客户端(API-first,无业务逻辑)。中文界面,文案外置(`lib/texts.ts`)。

## 运行

```bash
# 前置:API 在跑(dev profile → 8081)
pnpm install
BACKEND_URL=http://localhost:8081 pnpm run dev     # http://localhost:3000
```

- Next 把 `/api` 同源反代到 `BACKEND_URL`(默认 `http://localhost:8080`),浏览器零 CORS。
- 自部署 API 到别的源时用 `NEXT_PUBLIC_API_URL` 覆盖(直连,不再走反代)。
- 3000 被本机 PM 实例占用时:`BACKEND_URL=http://localhost:8081 pnpm exec next dev -p 3001`。

手工验收与 E2E 见 `docs/agent/testing.md`;用例沉淀在 `docs/testing/manual-cases/`。全站功能说明见 `docs/manual/USER-MANUAL.md`。

## 结构

```
app/login            登录(空库自动引导注册)
app/                 项目列表 + 我的(nav:项目 / 我的能力 / 词表 / 成员 / 站会 / 回收站)
app/p/[key]/         项目内视图:overview · board · flow · backlog · sprint · gantt · table · time
                     · milestones · releases
app/p/[key]/components   项目内共享组件(board 卡片/列/弹窗…)
app/p/[key]/i/[id]   item 详情(编辑 / 需求 / 判定 / 评论 / 依赖 / 清单 / 工时 / GitHub)
app/search           全局搜索
lib/api.ts           瘦客户端(token / 401 跳转 / bootstrap-or-login)
lib/texts.ts         文案(中文,集中定义)
components/          共享组件(判定行、信号 chip、列配置、指派、日期输入…)
```
