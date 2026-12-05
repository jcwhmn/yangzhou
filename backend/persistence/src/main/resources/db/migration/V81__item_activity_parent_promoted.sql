-- spec 0247(YPJ-161):活动日志新类型——parent_promoted(子条目侧:随父完成升为顶层)
-- / children_promoted(父侧:本次升为顶层的子条目清单)。同 V78 惯例只扩白名单,不建表不加列。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted'));