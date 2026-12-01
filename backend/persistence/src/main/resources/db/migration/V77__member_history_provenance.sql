-- YPJ-329(spec 0201):成员留痕来源/去向。join/leave 是同一行(added_at/removed_at),故来源记 from 组、去向记 to 组(null=自/回 Backlog),
-- 原因分列 added_reason(join)/removed_reason(leave)(disposition=随组完成处置/manual=手工指派)——单列会被 leave 覆盖 join(集成测试实锤)。
-- 取值对齐 V72 group_status_history.source「String+CHECK」范式。存量行不回填(算不出即不造,V72/V31 先例;UI 对 reason 空行不标注)。
-- from/to 指向他组:set null 不级联——本行归属本组历史,不随去向组消失。
-- shortcut: 曾为去向的空组被删后,原「→ B」退化为「→ Backlog」;需精确时改存组名快照(spec 0201 开放决策①)

alter table item_group_member_history
    add column from_group_object_id uuid,
    add column to_group_object_id   uuid,
    add column added_reason         varchar(20),
    add column removed_reason       varchar(20);

alter table item_group_member_history
    add constraint fk_item_group_member_history_from_group foreign key (from_group_object_id) references item_group (object_id) on delete set null,
    add constraint fk_item_group_member_history_to_group   foreign key (to_group_object_id)   references item_group (object_id) on delete set null,
    add constraint ck_item_group_member_history_reason
        check (added_reason in ('disposition', 'manual') and removed_reason in ('disposition', 'manual'));
