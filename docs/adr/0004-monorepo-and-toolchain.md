# 0004 — Monorepo 与工具链

后端(Gradle 多模块:domain / markdown / api / persistence / cli)、前端(Next.js)与文档同仓:单人全职开发,跨端改动常同时触及契约两端,单仓原子提交最省。工具链:**JDK 25(LTS,本机现行)**、Gradle Kotlin DSL、Flyway 做 Postgres migration。持久层:**Spring Data JDBC**(禁 JPA/Hibernate/Exposed)——沿用 chess 项目实战约定;本机 Postgres 由共享 compose 提供(`F:/code/docker-compose/postgresql`),不建项目本地 compose。契约流:api 模块导出 OpenAPI,cli/web 从契约生成 client——API-first 的物理形态(见 spec 0001 Implementation Decisions)。

## 修订记录

- **2026-12-21(YPJ-612,spec 0373)**:新增纯 Kotlin 模块 `markdown`(commonmark 解析 + 内容策略校验 + `plainText`)。理由:api(通知摘要/校验)与 cli(`items show`/导入兜底)需要**同一份** Markdown 纯文本与策略实现,而 cli 不依赖 api/domain;两份复制必然漂。该模块零 Spring、零 DB,依赖仅 commonmark-java(BSD-2)与构建期从仓库根拷入的 `content-policy.json`。
