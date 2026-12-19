-- YPJ-587(spec 0351 / docs/planning/2026-12-19-数据库读取审计.md §4):读路径补 4 条缺失索引。只加索引,不改查询、不改表。
-- 审计列的 5 条里 item_git_ref(repo, kind, ref) 已被 V12 的 uk_item_git_ref_repo_kind_ref 覆盖(唯一约束=唯一索引),不重复建。
-- 普通 CREATE INDEX(V108 同口径):表规模小,CONCURRENTLY 需关事务且失败留 invalid 索引。
create index idx_milestone_item_item on milestone_item (item_object_id);
create index idx_release_item_item   on release_item (item_object_id);
create index idx_board_item_order_item on board_item_order (item_object_id);
create index idx_item_activity_kind_created on item_activity (kind, created_at);
