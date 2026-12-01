-- YPJ-330(spec 0202):活动日志新类型 membership_changed(归属变更;old=来源组/Backlog,new=去向组/Backlog,
-- 处置路径 new 尾缀理由标签,同 status_changed 范式)。同 V16/V40/V71/V76 惯例只扩白名单,不建表不加列。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed'));
