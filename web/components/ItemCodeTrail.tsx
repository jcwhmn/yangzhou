// spec 0306(YPJ-520):item 编号展示「子 ← 父」——子编号在前且大字(主体),父编号在后小字灰,
// 五处(看板卡/backlog/table/sprint 表/详情页头)共用,消除各自拼接 parentNumber 字符串。
import { Chip, Stack, Tooltip, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";

export function ItemCodeTrail({
  number,
  parentNumber,
  selfHref,
  parentHref,
  numberAs = "text",
  shorten,
}: {
  number: string;
  parentNumber?: string | null;
  /** 缺省 = 纯文本(卡片/详情页头:整卡/页头已承载跳转) */
  selfHref?: string;
  /** 父条目链接;无 parentNumber 时不渲染 */
  parentHref?: string;
  /** 卡片与页头的子编号用现有 outlined Chip,表格用 body2 文字 */
  numberAs?: "text" | "chip" | "strong";
  /** spec 0307(YPJ-521):看板卡缩略显示 `521`(tooltip 仍给全号);其它视图不传 */
  shorten?: (full: string) => string;
}) {
  const shown = shorten ? shorten(number) : number;
  const child =
    numberAs === "chip" ? (
      <Chip label={shown} size="small" variant="outlined" />
    ) : numberAs === "strong" ? (
      // spec 0307:看板卡的编号锚点(去 chip 边框,加粗成文字主角)
      <Typography
        component="span"
        sx={{
          whiteSpace: "nowrap",
          fontWeight: 600,
          fontSize: tokens.font.md,
          lineHeight: 1.2,
        }}
      >
        {shown}
      </Typography>
    ) : (
      <Typography variant="body2" sx={{ whiteSpace: "nowrap" }}>
        {shown}
      </Typography>
    );
  return (
    <Stack
      direction="row"
      spacing={0.5}
      alignItems={numberAs === "text" ? "baseline" : "center"}
      sx={{ whiteSpace: "nowrap" }}
    >
      {selfHref ? (
        <Link href={selfHref} prefetch={false} style={{ color: "inherit" }}>
          {child}
        </Link>
      ) : shorten ? (
        <Tooltip title={t.board.cardNumber(number)}>{child}</Tooltip>
      ) : (
        child
      )}
      {parentNumber && parentHref && (
        <Link
          href={parentHref}
          prefetch={false}
          style={{ textDecoration: "none" }}
          onClick={(e) => e.stopPropagation()}
        >
          {/* spec 0307:父编号弱于主编号(text.disabled),hover 回主色提示可点 */}
          <Typography
            variant="caption"
            color="text.disabled"
            sx={{
              whiteSpace: "nowrap",
              "&:hover": { color: "primary.main", textDecoration: "underline" },
            }}
          >
            <Tooltip title={t.board.cardParent(parentNumber)}>
              <span>
                {t.item.parentArrow}{" "}
                {shorten ? shorten(parentNumber) : parentNumber}
              </span>
            </Tooltip>
          </Typography>
        </Link>
      )}
    </Stack>
  );
}

export default ItemCodeTrail;
