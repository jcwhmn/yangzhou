-- YPJ-403(spec 0261 §回收站 B2):软删清组籍行(leave 记 deleted),恢复尽量回原组(join 记 restore);原因 CHECK 白名单加两值。
ALTER TABLE item_group_member_history DROP CONSTRAINT ck_item_group_member_history_reason;
ALTER TABLE item_group_member_history
    ADD CONSTRAINT ck_item_group_member_history_reason
        CHECK (added_reason IN ('disposition', 'manual', 'restore') AND removed_reason IN ('disposition', 'manual', 'deleted'));
-- 存量对齐:回收站 item 的残留组籍行按新语义补 leave(deleted)后清掉,组籍表 = 活成员真相
UPDATE item_group_member_history h
   SET removed_at = i.deleted_at, removed_reason = 'deleted'
  FROM item i
 WHERE h.item_object_id = i.object_id AND i.deleted_at IS NOT NULL AND h.removed_at IS NULL;
DELETE FROM item_group_member m USING item i
 WHERE m.item_object_id = i.object_id AND i.deleted_at IS NOT NULL;
