-- spec 0315(YPJ-464):sprint 主题与容量字段化(形状对齐 item 预估 V61)
ALTER TABLE item_group ADD COLUMN theme VARCHAR(200) NULL;
ALTER TABLE item_group ADD COLUMN capacity_value DOUBLE PRECISION NULL;
ALTER TABLE item_group ADD COLUMN capacity_unit VARCHAR(8) NULL
    CONSTRAINT ck_item_group_capacity_unit CHECK (capacity_unit IN ('hour', 'day'));
