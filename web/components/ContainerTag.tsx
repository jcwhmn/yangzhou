/** YPJ-649(spec 0396):伞票(纯父票)标记 —— 看板卡片与表格行共用。
 *  container 由后端派生(spec 0276:有未删子票的父票),前端只读不判。
 *  用 caption 不用 Chip:Chip 最小高度 24px 会把卡面首行撑高,破 spec 0307 三行定稿密度。 */
import { Tooltip, Typography } from "@mui/material";
import { t } from "@/lib/texts";

export default function ContainerTag({ testId }: { testId?: string }) {
  return (
    <Tooltip title={t.board.containerHint}>
      <Typography
        component="span"
        variant="caption"
        data-testid={testId}
        aria-label={t.board.containerHint}
        sx={{
          color: "text.secondary",
          border: "1px solid",
          borderColor: "divider",
          borderRadius: 0.5,
          px: 0.4,
          lineHeight: 1.4,
          whiteSpace: "nowrap",
        }}
      >
        {t.board.containerChip}
      </Typography>
    </Tooltip>
  );
}
