"use client";

import { Button, Chip, Stack } from "@mui/material";
import { t } from "@/lib/texts";
import { disambiguateNames } from "@/lib/memberNames";
import { BLOCKED_LABEL } from "@/components/BlockedChip";
import type { Filter } from "../types";

/** S7:assignee 过滤 chips + 拉入入口;sprint 范围由后端 board 端点决定(YPJ-29)。过滤态留 page(派生 filtered 亦在 page)。 */
export default function FilterChips({
  filter,
  onFilterChange,
  memberOptions,
  onOpenPull,
}: {
  filter: Filter;
  onFilterChange: (filter: Filter) => void;
  memberOptions: string[];
  onOpenPull: () => void;
}) {
  // YPJ-277(spec 0204):成员 chip 多选切换;点任一侧清另一侧(互斥)
  const toggleMember = (name: string) =>
    onFilterChange(
      filter.includes(name)
        ? filter.filter((n) => n !== name)
        : [
            ...filter.filter((n) => n !== "unassigned" && n !== "blocked"),
            name,
          ],
    );
  // YPJ-599:同名成员加序号区分;过滤值仍用原名
  const labels = disambiguateNames(memberOptions);
  return (
    <Stack
      data-testid="filter-chips" // e2e 锚点:卡片同名片 chip 会撞 strict mode(A73)
      direction="row"
      spacing={1}
      sx={{ mb: 2 }}
      flexWrap="wrap"
      useFlexGap
    >
      <Chip
        label={t.filter.all}
        size="small"
        color={filter.length === 0 ? "primary" : "default"}
        onClick={() => onFilterChange([])}
      />
      <Chip
        label={t.filter.unassigned}
        size="small"
        color={filter.includes("unassigned") ? "primary" : "default"}
        onClick={() => onFilterChange(["unassigned"])}
      />
      <Chip
        label={BLOCKED_LABEL}
        size="small"
        color={filter.includes("blocked") ? "primary" : "default"}
        onClick={() => onFilterChange(["blocked"])}
      />
      <Button size="small" variant="outlined" onClick={onOpenPull}>
        {t.board.pullItem}
      </Button>
      {memberOptions.map((name, i) => (
        <Chip
          key={name}
          label={`👤 ${labels[i]}`}
          size="small"
          color={filter.includes(name) ? "primary" : "default"}
          onClick={() => toggleMember(name)}
        />
      ))}
    </Stack>
  );
}
