-- spec 0335(YPJ-546):comment 里 @<精确显示名> → 该成员收 kind='mentioned'(唤醒源)。
-- 同 V82 惯例只扩白名单,不建表不加列。
alter table notification drop constraint ck_notification_kind;
alter table notification add constraint ck_notification_kind
    check (kind in ('status_changed', 'assigned', 'commented', 'parent_promoted', 'mentioned'));
