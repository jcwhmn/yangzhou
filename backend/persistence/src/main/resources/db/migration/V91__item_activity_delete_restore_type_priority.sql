-- spec 0271(YPJ-388):活动日志新类型——deleted(删除)/restored(回收站恢复)/type_changed/priority_changed。
-- 同 V78/V81/V83 惯例只扩白名单,不建表不加列。
-- deleted/restored 只在子树根条目写一行;new = 「含 N 个子条目」,叶子为 null(台账 §二.3:null = 不适用)。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed',
                    'deleted', 'restored', 'type_changed', 'priority_changed'));