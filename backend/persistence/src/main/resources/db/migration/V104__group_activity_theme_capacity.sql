-- spec 0315(YPJ-464):组级事件 kind 白名单扩值——主题/容量字段变更留痕
ALTER TABLE group_activity DROP CONSTRAINT ck_group_activity_kind;
ALTER TABLE group_activity ADD CONSTRAINT ck_group_activity_kind
    CHECK (kind IN ('renamed', 'dates_changed', 'parent_changed', 'closure', 'theme_changed', 'capacity_changed'));
