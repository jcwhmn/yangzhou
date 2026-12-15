-- YPJ-506(spec 0296):项目周起始日 1=周一 … 7=周日(对齐 ISO DayOfWeek.value);缺省 1,存量行为不变
ALTER TABLE project
    ADD COLUMN week_start_day INT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_project_week_start_day CHECK (week_start_day BETWEEN 1 AND 7);