-- YPJ-657(spec 0424):参与者与工作角色。
-- 1) attribute_definition kind 加 role;2) 新表 item_participant;3) 既有 workspace 补种 6 个默认角色;
-- 4) item_activity 白名单扩 participant_added/participant_removed(40 → 42)。

alter table attribute_definition drop constraint ck_attribute_definition_kind;
alter table attribute_definition add constraint ck_attribute_definition_kind
    check (kind in ('skill', 'label', 'category', 'custom', 'role'));

create table item_participant (
    id                   bigint generated always as identity primary key,
    object_id            uuid         not null,
    item_object_id       uuid         not null,
    member_object_id     uuid         not null,
    role_object_id       uuid         not null,
    source               varchar(16)  not null,
    added_at             timestamptz  not null default now(),
    removed_at           timestamptz,
    created_by_object_id uuid,
    constraint uk_item_participant_object_id unique (object_id),
    constraint ck_item_participant_source check (source in ('manual', 'workflow', 'derived')),
    constraint fk_item_participant_item   foreign key (item_object_id) references item (object_id) on delete cascade,
    constraint fk_item_participant_member foreign key (member_object_id) references member (object_id) on delete cascade,
    constraint fk_item_participant_role   foreign key (role_object_id) references attribute_definition (object_id)
);

create unique index uq_participant_active
    on item_participant (item_object_id, member_object_id, role_object_id) where removed_at is null;
create index idx_item_participant_item on item_participant (item_object_id);

insert into attribute_definition (object_id, workspace_object_id, name, kind, leveled, created_at, updated_at)
select gen_random_uuid(), w.object_id, r.name, 'role', false, now(), now()
from workspace w
cross join (values ('developer'), ('frontend'), ('backend'), ('qa'), ('reviewer'), ('po')) as r(name)
where not exists (
    select 1 from attribute_definition a
    where a.workspace_object_id = w.object_id and a.name = r.name
);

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
                    'participant_added', 'participant_removed'));
