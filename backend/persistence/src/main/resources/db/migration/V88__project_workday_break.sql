-- YPJ-399(spec 0258):项目午休窗(可空=无午休;工时引擎休息减法用)
ALTER TABLE project
    ADD COLUMN workday_break_start VARCHAR(5),
    ADD COLUMN workday_break_end VARCHAR(5);
