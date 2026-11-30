-- spec 0197(YPJ-320):item 标签 = kind=label 词表在 item 上的多对多附着;与 requirement(能力需求,进引擎)/
-- item_attribute(custom 键值)并列,domain 零感知。列集对齐 item_attribute(V40/V41/V41 审计列)。

create table item_label (
    id                             bigint generated always as identity primary key,
    object_id                      uuid         not null,
    item_object_id                 uuid         not null,
    attribute_definition_object_id uuid         not null,
    created_at                     timestamptz  not null default now(),
    updated_at                     timestamptz  not null default now(),
    created_by_object_id           uuid,
    updated_by_object_id           uuid,
    constraint uk_item_label_object_id unique (object_id),
    constraint uk_item_label_item_attr unique (item_object_id, attribute_definition_object_id),
    constraint fk_item_label_item foreign key (item_object_id) references item (object_id) on delete cascade,
    constraint fk_item_label_attr foreign key (attribute_definition_object_id) references attribute_definition (object_id)
);

create index idx_item_label_item on item_label using btree (item_object_id);

-- 活动日志新类型 label_changed(同 V16/V40/V71 惯例扩白名单)
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed'));
