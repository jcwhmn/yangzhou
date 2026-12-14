-- YPJ-484(spec 0294):CI check 红自动留痕——新 activity kind:ci_failed
-- 惯例(V95/V96/V98/V99):drop+add 全量重写白名单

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
                    'ci_failed'));
