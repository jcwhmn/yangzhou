-- YPJ-448(spec 0284 §3.3):workspace PAT 加密落库——加版本列支持后续密钥轮换;
-- github_token 列型不变,存量明文由 PatPlaintextMigrator 启动时就地转 enc_v1:<b64>(幂等,只迁无前缀行)
alter table workspace add column pat_key_version integer;
