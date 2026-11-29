-- spec 0192(YPJ-314):角色取值改名 editor→lead;viewer→member = 池基础,不落库
-- 契约变更:member_role.role ∈ {admin, lead}(member 刻意不可落库,由 CHECK 保证)
-- 顺序纪律(2026-11-30 事故复盘):必须先撤旧 CHECK 再迁数据——旧 CHECK 只认 admin/editor/viewer,
-- 原地改值会被它拒(Testcontainers 全新库零角色行曾掩盖此错,假绿;A65 台账)

-- ① 撤旧 CHECK
alter table member_role drop constraint ck_member_role_scope;

-- ② editor 行原位改 lead(行数不变,uk_member_role_assignment 不受影响)
update member_role set role = 'lead' where role = 'editor';

-- ③ viewer 行删除:viewer→member = 基础权限;持有人降回池成员
--    安全性:setRole 授角色前置校验「成员在池」,viewer 行必伴池行,删行不掉池
delete from member_role where role = 'viewer';

-- ④ CHECK 对齐 Role enum(admin=workspace 级 project_id NULL;lead=项目级)
alter table member_role add constraint ck_member_role_scope check (
    (role = 'admin' and project_id is null)
    or (role = 'lead' and project_id is not null)
);
