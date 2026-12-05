-- spec 0240 §3(YPJ-371):updated_at = 当前 jti 签发时刻(登录刷新);created_at 保持首次注册语义。
-- A88 误导根因:登录对同一行原地 UPSERT jti,created_at 实为「首次登录时间」,不代表当前 jti 签发时刻。
alter table member_token add column updated_at timestamptz not null default now();
-- 存量行回填:该行 jti 即首次签发,updated_at 等值 created_at
update member_token set updated_at = created_at;
