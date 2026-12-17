-- YPJ-553(spec 0320):子票开工父票联动——父票联动迁移留痕 source=auto_child,扩 source 白名单。
alter table item_status_history drop constraint ck_item_status_history_source;

alter table item_status_history add constraint ck_item_status_history_source
    check (source in ('created', 'manual', 'github', 'auto_child'));
