-- spec 0254 v2(YPJ-271 §〇 数据面):
-- ① time_entry 需要区分手写/派生行——重算只删重建 auto 行,冻结/手写行永不覆盖;
-- ② 分支区间起点必须冻结一次(重算幂等;事件 backfill 出更早 commit 时起点不得漂)。
alter table time_entry add column source varchar(16) not null default 'manual';
alter table time_entry
    add constraint ck_time_entry_source check (source in ('manual', 'auto'));

alter table item_git_ref add column work_started_at timestamptz;