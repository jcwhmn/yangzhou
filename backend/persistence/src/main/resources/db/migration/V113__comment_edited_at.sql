-- spec 0399(YPJ-618):评论编辑时刻 —— 「已编辑」标记的唯一真值(NULL = 从未编辑)
-- 不用 updated_at 比较作判据:@CreatedDate 与 @LastModifiedDate 同瞬写,亚秒/微秒抖动会误报
ALTER TABLE comment ADD COLUMN edited_at TIMESTAMPTZ;
