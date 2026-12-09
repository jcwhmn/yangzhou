-- YPJ-387(spec 0270):组时间线二期——成员进出行补操作人与原因白名单,组级事件落新表。
-- 有序:三源(kind=status/member/group)拼装视图,统一 actor 列;存量行皆空(算不出即不造,V72/V31 先例)。
-- 组删除仍是硬删(group_status_history / item_group_member_history / group_activity 均 on delete cascade),本票不做删除留痕(2026-12-09 拍板)。

-- ==== 1. actor 列 ====
ALTER TABLE group_status_history ADD COLUMN actor_member_object_id uuid;
ALTER TABLE group_status_history ADD CONSTRAINT fk_group_status_history_actor_member_object_id
    FOREIGN KEY (actor_member_object_id) REFERENCES member (object_id);

ALTER TABLE item_group_member_history ADD COLUMN actor_member_object_id uuid;
ALTER TABLE item_group_member_history ADD CONSTRAINT fk_item_group_member_history_actor_member_object_id
    FOREIGN KEY (actor_member_object_id) REFERENCES member (object_id);

-- ==== 2. 成员进出原因白名单扩值 ====
-- join:created(新建直挂)/manual/disposition/restore/reopen/board;leave:manual/disposition/deleted。null=存量/不标注。
ALTER TABLE item_group_member_history DROP CONSTRAINT ck_item_group_member_history_reason;
ALTER TABLE item_group_member_history ADD CONSTRAINT ck_item_group_member_history_reason
    CHECK (added_reason IN ('created', 'manual', 'disposition', 'restore', 'reopen', 'board')
       AND removed_reason IN ('manual', 'disposition', 'deleted'));

-- ==== 3. 组级事件表 ====
-- kind:renamed(改名)/dates_changed(起止)/parent_changed(搬父)/closure(收尾聚合:移出 N 条 → 去向)。
-- from_value/to_value 存渲染快照文本(名称/日期区间/条数);actor 空 = 系统。
CREATE TABLE group_activity (
    id              bigint generated always as identity primary key,
    object_id       uuid        not null,
    group_object_id uuid        not null,
    kind            varchar(20) not null,
    from_value      text,
    to_value        text,
    actor_member_object_id uuid,
    created_at      timestamptz not null default now(),

    CONSTRAINT uk_group_activity_object_id UNIQUE (object_id),
    CONSTRAINT fk_group_activity_group FOREIGN KEY (group_object_id) REFERENCES item_group (object_id) ON DELETE CASCADE,
    CONSTRAINT fk_group_activity_actor_member_object_id FOREIGN KEY (actor_member_object_id) REFERENCES member (object_id),
    CONSTRAINT ck_group_activity_kind CHECK (kind IN ('renamed', 'dates_changed', 'parent_changed', 'closure'))
);

CREATE INDEX idx_group_activity_group ON group_activity (group_object_id, created_at);