-- YPJ-573(spec 0337):搜索 trigram + 通知/item_group 复合索引。只加扩展与索引,不改表。
-- 普通 CREATE INDEX(用户拍板 D2):表规模小,CONCURRENTLY 需关事务且失败留 invalid 索引;
-- 若将来表过百万行再立票换 CONCURRENTLY。
create extension if not exists pg_trgm;

create index idx_item_title_trgm       on item using gin (title gin_trgm_ops);
create index idx_item_description_trgm on item using gin (description gin_trgm_ops);
create index idx_item_attribute_value_trgm on item_attribute using gin (value gin_trgm_ops);

create index idx_notification_recipient_created on notification (recipient_member_object_id, created_at desc);
create index ix_item_group_project_created     on item_group (project_object_id, created_at);
