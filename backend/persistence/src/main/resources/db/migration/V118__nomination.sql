-- YPJ-658(spec 0422 §4.3/§6.2):提名闭环。
-- 1) 新表 nomination;2) item_activity kind 白名单扩 nominated/nomination_*(42 → 47);
-- 3) item_activity reason 白名单扩 claimed/reassigned/superseded(提名作废原因)。

create table nomination (
    id                        bigint generated always as identity primary key,
    object_id                 uuid         not null,
    item_object_id            uuid         not null,
    nominee_member_object_id  uuid         not null,
    nominator_member_object_id uuid        not null,
    role_object_id            uuid         not null,
    target                    varchar(16)  not null,
    status                    varchar(16)  not null,
    reason                    varchar(32),
    message                   varchar(500),
    note                      varchar(500),
    expires_at                timestamptz,
    responded_at              timestamptz,
    created_at                timestamptz  not null default now(),
    created_by_object_id      uuid,
    constraint uk_nomination_object_id unique (object_id),
    constraint ck_nomination_target check (target in ('owner', 'participant')),
    constraint ck_nomination_status check (status in ('pending', 'accepted', 'declined', 'cancelled', 'expired')),
    constraint ck_nomination_reason check (reason in ('claimed', 'reassigned', 'superseded')),
    constraint fk_nomination_item      foreign key (item_object_id) references item (object_id) on delete cascade,
    constraint fk_nomination_nominee   foreign key (nominee_member_object_id) references member (object_id) on delete cascade,
    constraint fk_nomination_nominator foreign key (nominator_member_object_id) references member (object_id) on delete cascade,
    constraint fk_nomination_role      foreign key (role_object_id) references attribute_definition (object_id)
);

-- spec 0422 §6.2:同 item+nominee+role 只允许一条 pending
create unique index uq_nomination_pending
    on nomination (item_object_id, nominee_member_object_id, role_object_id) where status = 'pending';
create index idx_nomination_nominee_status on nomination (nominee_member_object_id, status);
create index idx_nomination_item_status on nomination (item_object_id, status);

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
                    'relation_added', 'relation_removed',
                    'time_logged', 'time_started', 'time_stopped',
                    'time_edited', 'time_deleted', 'reported',
                    'claimed', 'reassigned',
                    'ci_failed', 'auto_rescheduled',
                    'participant_added', 'participant_removed',
                    'nominated', 'nomination_accepted', 'nomination_declined',
                    'nomination_cancelled', 'nomination_expired'));

alter table item_activity drop constraint ck_item_activity_reason;
alter table item_activity add constraint ck_item_activity_reason
    check (reason in ('promote_auto', 'promote_restore', 'detach_manual', 'attach_manual',
                      'claimed', 'reassigned', 'superseded'));

alter table notification drop constraint ck_notification_kind;
alter table notification add constraint ck_notification_kind
    check (kind in ('status_changed', 'assigned', 'commented', 'parent_promoted', 'mentioned',
                    'auto_rescheduled', 'nomination'));
