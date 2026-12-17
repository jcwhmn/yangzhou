-- YPJ-512(spec 0320):服务端缩略图——attachment 加可空 thumbnail_key。
-- 缩略对象是派生物(thumbnail.png 由原图生成),存量行 null = 无缩略图,零回填;
-- 生成时机 = 前端直传成功后显式 finalize(A2 拍板),list 纯读不变。

alter table attachment add column thumbnail_key varchar(520);
