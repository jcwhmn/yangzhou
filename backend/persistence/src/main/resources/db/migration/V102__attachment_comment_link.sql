-- YPJ-500(spec 0301):comment 级附件——attachment 加可空 comment_object_id。
-- FK 用 object_id UUID 列(V98 房规);评论删除 → 附件行 set null 留存为 item 级(D2 拍板采纳);
-- 存量行 null = 天然 item 级,零回填;S3 字节流不经后端不变。

alter table attachment add column comment_object_id uuid;

alter table attachment
    add constraint fk_attachment_comment foreign key (comment_object_id) references comment (object_id) on delete set null;

create index ix_attachment_comment on attachment(comment_object_id);
