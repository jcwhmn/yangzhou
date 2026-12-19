"use client";

import { Button, Chip, Stack } from "@mui/material";
import { MemberAvatar } from "@/components/MemberAvatar";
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
          // 与 BoardCard 同源头像(首字母 + name 派生色),便于认人(原 emoji 占位无辨识度)
          avatar={<MemberAvatar name={name} size={24} />}
          // YPJ-599:同名成员加序号区分;过滤值仍用原名
          label={labels[i]}
          // 头像里的首字母会进可访问名("M me"),显式 aria-label 固定为原名 → e2e 与读屏都稳定
          aria-label={name}
          size="small"
          color={filter.includes(name) ? "primary" : "default"}
          onClick={() => toggleMember(name)}
        />
      ))}
    </Stack>
  );
}
