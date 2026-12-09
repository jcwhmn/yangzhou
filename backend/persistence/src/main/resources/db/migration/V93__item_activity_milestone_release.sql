-- spec 0274(YPJ-419):活动日志新类型——里程碑挂摘 / release 挂摘。
-- 同 V78/V81/V83/V91/V92 惯例只扩白名单,不建表不加列。
-- old/new = 名称(里程碑无编号;release 用 name,与前端 releaseName 同口径)。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed',
                    'deleted', 'restored', 'type_changed', 'priority_changed',
                    'checklist_added', 'checklist_removed',
                    'dependency_added', 'dependency_removed',
                    'milestone_changed', 'release_changed'));