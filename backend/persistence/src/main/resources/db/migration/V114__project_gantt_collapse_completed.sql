-- YPJ-266(spec 0409):甘特「已完成组」默认收起(项目级选项)
-- false(默认)= 默认展开;true = 默认收起(旧行为)。存量项目一并切到默认展开(票面:用户倾向不折叠)
alter table project
    add column gantt_collapse_completed boolean not null default false;