-- spec 0290(YPJ-470):item 报告人——业务字段(谁提的需求/问题),独立于 created_by 审计列(谁按了创建按钮)。
-- 可空 + 无 DB 默认:新建由 API 恒写入当前用户,历史行回填 created_by;
-- FK 用 on delete set null(同 fk_item_assignee,V5 房规「人走了,事还在」——NOT NULL 会让删号触发约束错)。
alter table item add column reporter_object_id uuid;

alter table item
    add constraint fk_item_reporter foreign key (reporter_object_id) references member (object_id) on delete set null;

create index idx_item_reporter on item (reporter_object_id);

update item set reporter_object_id = created_by_object_id where reporter_object_id is null;

-- 活动白名单扩 1 kind(37 → 38):reported(drop+add 同 V95/V96 惯例)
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
                    'time_edited', 'time_deleted', 'reported'));