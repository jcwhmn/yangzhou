-- spec 0275(YPJ-417):升顶层原因结构化 + 父项侧留痕补齐。
-- reason 列 + CHECK 四值;存量不回填(V77 先例)。kind 白名单 28 → 30(parent_attached/parent_detached)。
alter table item_activity add column reason varchar(20);
alter table item_activity add constraint ck_item_activity_reason
    check (reason in ('promote_auto', 'promote_restore', 'detach_manual', 'attach_manual'));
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
                    'milestone_changed', 'release_changed'));
