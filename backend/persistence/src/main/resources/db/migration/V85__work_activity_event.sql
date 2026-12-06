-- YPJ-270(spec 0253,259a):可观测活动事件出口(append-only;幂等键唯一)
-- commit / PR 状态由采集钩子写入;B 切片(YPJ-271)消费为工时段。状态迁移复用 item_status_history,不复制。
create table work_activity_event (
    id           bigint generated always as identity primary key,
    object_id    uuid         not null,
    item_object_id uuid       not null,
    kind         varchar(20)  not null,
    source       varchar(16)  not null,
    occurred_at  timestamptz  not null,
    actor_login  varchar(100),
    dedupe_key   varchar(300) not null,
    payload      text,
    created_at   timestamptz  not null default now(),
    constraint uk_work_activity_event_object_id unique (object_id),
    constraint uk_work_activity_event_dedupe    unique (dedupe_key),
    constraint fk_work_activity_event_item      foreign key (item_object_id) references item (object_id) on delete cascade,
    constraint ck_work_activity_event_kind      check (kind in ('commit', 'pr_opened', 'pr_merged', 'pr_closed')),
    constraint ck_work_activity_event_source    check (source in ('webhook', 'sync', 'read', 'finalize'))
);

create index idx_work_activity_event_item on work_activity_event (item_object_id, occurred_at);