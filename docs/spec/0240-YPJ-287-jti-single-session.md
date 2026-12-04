# spec 0240 — YPJ-287 单点登录:同类型会话踢旧(jti 注册表)

> 来源:YPJ-287(单点登录:同类型会话踢旧)。父级 spec 0177 §4.2/§4.3/§4.5 已 defer 的 jti 注册表方案。本文件为其落地实现契约。

## 1. 需求

同类型(web/cli)会话单点登录:同一 `(member_id, client_type)` 仅保留最新签发的 token。
新登录使旧 token 立即失效;不同 client_type 互不影响。

## 2. 设计

- JWT 增加 `jti` claim(UUID),与 `ct`(client type)、`iat` 并存。
- 新增 `member_token` 表,每 `(member_id, client_type)` 一行,记录当前有效 `jti`。
- 登录成功:UPSERT `member_token`,以新 `jti` 覆盖旧值。
- `JwtAuthFilter` 验签后:校验 `ct`、`jti`;若 `member_token` 中 `(member_id, client_type)` 的 `jti` 与本 token 不一致 → 401。
- 黑名单(禁用/重置/复职)逻辑保持:与 jti 校验并列。

## 3. 表结构(migration V79)

```sql
create table member_token (
    id          bigint generated as identity primary key,
    object_id   uuid not null,
    member_id   bigint not null,
    client_type varchar(16) not null,
    jti         uuid not null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    constraint uk_member_token_object_id unique (object_id),
    constraint uk_member_token_member_client unique (member_id, client_type),
    constraint fk_member_token_member foreign key (member_id) references member (id) on delete cascade,
    constraint ck_member_token_client_type check (client_type in ('WEB','CLI'))
);
```

## 4. 兼容(存量 token)

- 无 `jti` 的旧 token:按“代际”收益,容许其按 TTL 自然过期(web 8h / cli 30d),不强制重登;新 token 一律带 `jti`。
- `jti` 与 `(member_id, client_type)` 不匹配:拒绝。
- 黑名单有效行:拒绝。

> 需用户复核:是否接受旧 token 自然过期(而非立即全员重登)。

## 5. 验收

- [ ] 同一 client_type 二次登录后,旧 token 立即 401,新 token 200。
- [ ] 不同 client_type 登录互不影响(web 与 cli 并存)。
- [ ] 无 jti 旧 token 在 TTL 内仍可用。
- [ ] 黑名单/禁用仍生效。
- [ ] 单元:JwtAuthFilter 校验 jti;generate 含 jti。
- [ ] 集成:登录换新后旧 token 失效。