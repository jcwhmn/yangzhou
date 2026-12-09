-- spec 0273(YPJ-418):活动日志新类型——清单加/删、依赖加/删。
-- 同 V78/V81/V83/V91 惯例只扩白名单,不建表不加列。
-- old/new:清单 = 条目文本;依赖 = 对方编号(本 item 视角一行,不双向写)。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed',
                    'deleted', 'restored', 'type_changed', 'priority_changed',
                    'checklist_added', 'checklist_removed',
                    'dependency_added', 'dependency_removed'));