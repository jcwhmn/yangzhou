-- YPJ-592(spec 0354):通知列表未读段走部分索引;已读段走 V108 idx_notification_recipient_created。
CREATE INDEX idx_notification_recipient_unread
    ON notification (recipient_member_object_id, created_at DESC)
    WHERE read_at IS NULL;
