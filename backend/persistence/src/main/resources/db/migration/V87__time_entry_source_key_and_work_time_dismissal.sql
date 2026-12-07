-- spec 0255(YPJ-272,259c):工时修正/删除 UI 的数据面。
-- ① time_entry.source_key:引擎派生段的稳定锚(区间派生);确认/修正冻结为 manual 时保留,作为冻结证明。
-- ② work_time_dismissal:删除抑制墓碑——重算时按区间从重建中挖掉(未收口分支尾段端点随重算漂移,
--    仅靠 source_key 精确匹配会复活,故额外落起止区间做重叠抑制;source_key 仍落,保契约与审计)。
alter table time_entry add column source_key varchar(200);

create table work_time_dismissal (
    id             bigint generated always as identity primary key,
    object_id      uuid         not null,
    item_object_id uuid         not null,
    source_key     varchar(200) not null,
    started_at     timestamptz  not null,
    ended_at       timestamptz  not null,
    dismissed_at   timestamptz  not null default now(),
    constraint uk_work_time_dismissal_object      unique (object_id),
    constraint uk_work_time_dismissal_item_source unique (item_object_id, source_key),
    constraint fk_work_time_dismissal_item        foreign key (item_object_id) references item (object_id) on delete cascade
);

create index idx_work_time_dismissal_item on work_time_dismissal (item_object_id);
