-- spec 0278(YPJ-389):票间通用关联(relates to)——与父子/依赖正交的纯阅览关系。
-- 无序对(least/greatest)+kind 唯一防双向重复;同项目限制在 service 层(与依赖一致,依赖 V20 同样无 project 列)。
-- 同 V76 惯例:建表 + 活动日志白名单扩两 kind(relation_added/relation_removed,30 → 32)同迁移。
create table item_relation (
    id                  bigint generated always as identity primary key,
    object_id           uuid        not null,
    item_object_id      uuid        not null,
    related_item_object_id uuid     not null,
    kind                varchar(32) not null,
    created_at          timestamptz not null default now(),
    constraint uk_item_relation_object_id unique (object_id),
    constraint ck_item_relation_self      check (item_object_id <> related_item_object_id),
    constraint ck_item_relation_kind      check (kind in ('relates_to')),
    constraint fk_item_relation_item      foreign key (item_object_id) references item (object_id) on delete cascade,
    constraint fk_item_relation_related   foreign key (related_item_object_id) references item (object_id) on delete cascade
);

create index idx_item_relation_item    on item_relation using btree (item_object_id);
create index idx_item_relation_related on item_relation using btree (related_item_object_id);

-- 表级 UNIQUE 不支持表达式(PG),无序对+kind 唯一用唯一索引表达
create unique index uk_item_relation_pair on item_relation
    (least(item_object_id, related_item_object_id), greatest(item_object_id, related_item_object_id), kind);

alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed',
                    'parent_attached', 'parent_detached',
                    'deleted', 'restored', 'type_changed', 'priority_changed',
                    'checklist_added', 'checklist_removed',
                    'dependency_added', 'dependency_removed',
                    'milestone_changed', 'release_changed',
                    'relation_added', 'relation_removed'));
