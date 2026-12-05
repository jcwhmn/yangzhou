-- spec 0247(YPJ-161) D3(2026-12-06 用户拍板:要通知):被升为顶层的子条目负责人收一条通知。
-- 同 V78 惯例只扩白名单,不建表不加列。
alter table notification drop constraint ck_notification_kind;
alter table notification add constraint ck_notification_kind
    check (kind in ('status_changed', 'assigned', 'commented', 'parent_promoted'));
