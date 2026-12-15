// spec 0306(YPJ-520):item 编号展示「子 ← 父」——子编号在前且大字(主体),父编号在后小字灰,
// 五处(看板卡/backlog/table/sprint 表/详情页头)共用,消除各自拼接 parentNumber 字符串。
import { Chip, Stack, Typography } from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";

export function ItemCodeTrail({
  number,
  parentNumber,
  selfHref,
  parentHref,
  numberAs = "text",
}: {
  number: string;
  parentNumber?: string | null;
  /** 缺省 = 纯文本(卡片/详情页头:整卡/页头已承载跳转) */
  selfHref?: string;
  /** 父条目链接;无 parentNumber 时不渲染 */
  parentHref?: string;
  /** 卡片与页头的子编号用现有 outlined Chip,表格用 body2 文字 */
  numberAs?: "text" | "chip";
}) {
  const child =
    numberAs === "chip" ? (
      <Chip label={number} size="small" variant="outlined" />
    ) : (
      <Typography variant="body2" sx={{ whiteSpace: "nowrap" }}>
        {number}
      </Typography>
    );
  return (
    <Stack
      direction="row"
      spacing={0.5}
      alignItems={numberAs === "chip" ? "center" : "baseline"}
      sx={{ whiteSpace: "nowrap" }}
    >
      {selfHref ? (
        <Link href={selfHref} style={{ color: "inherit" }}>
          {child}
        </Link>
      ) : (
        child
      )}
      {parentNumber && parentHref && (
        <Link
          href={parentHref}
          style={{ textDecoration: "none" }}
          onClick={(e) => e.stopPropagation()}
        >
          <Typography
            variant="caption"
            color="text.secondary"
            sx={{ whiteSpace: "nowrap" }}
          >
            {t.item.parentArrow} {parentNumber}
          </Typography>
        </Link>
      )}
    </Stack>
  );
}

export default ItemCodeTrail;
