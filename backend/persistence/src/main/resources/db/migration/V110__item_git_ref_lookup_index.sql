-- YPJ-587(spec 0351)补一条:V109 头部「item_git_ref(repo, kind, ref) 已被 V12 唯一索引覆盖」的立论有误。
-- V37__item_git_ref_m2m.sql:5 已 drop constraint uk_item_git_ref_repo_kind_ref(1:1 锚点放开为每票唯一);
-- V41__fk_object_id.sql:291 换成 uk_item_git_ref_item_repo_kind_ref(item_object_id, repo, kind, ref),前导列不是 repo。
-- 故 findByRepoAndKindAndRef(repo, kind, ref)(webhook/branch/同步/工时四处)无索引可用,983 行实测 Rows Removed by Filter: 982。
-- 不改 V109:它已在 yangzhou_test 落库(checksum 已记),改内容会让 Flyway validate 失败。
create index idx_item_git_ref_repo_kind_ref on item_git_ref (repo, kind, ref);
