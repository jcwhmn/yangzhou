-- spec 0247(YPJ-161) D5(2026-12-06 拍板:允许重挂到已完成父下,但必须留痕):活动日志新类型 parent_changed。
-- old = 原父编号(null = 原本无父),new = 新父编号。升为顶层走 parent_promoted(独立事件),不重复记本行。
alter table item_activity drop constraint ck_item_activity_kind;
alter table item_activity add constraint ck_item_activity_kind
    check (kind in ('created', 'status_changed', 'title_changed', 'description_changed',
                    'assigned', 'unassigned', 'requirement_changed', 'github_status_changed',
                    'github_branch_created', 'dates_changed', 'attribute_changed', 'estimate_changed',
                    'close_reason_changed', 'label_changed', 'membership_changed',
                    'parent_promoted', 'children_promoted', 'parent_changed'));