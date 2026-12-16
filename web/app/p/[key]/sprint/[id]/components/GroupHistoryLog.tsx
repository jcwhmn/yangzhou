"use client";
// YPJ-284(spec 0175):组时间线(仿 item ActivityTab 简版)——组迁移 + 成员进出,DESC 后进先见。
// YPJ-387(spec 0270):成员进出原因/操作人 + 组级事件(改名/起止/搬父/收尾);前端分页(首屏 50,加载更多,后端仍全量)。
// 自取数;ver=页面数据版本号(sprintVer),任何影响时间线的动作都会 bump → 重拉。存量组经成员史即有数据,纯空显示空态。
import { useEffect, useState } from "react";
import { Box, Button, Stack, Typography } from "@mui/material";
import { api } from "@/lib/api";
import { fmtDateTime } from "@/components/FactRow";

type Row = {
  objectId: string;
  kind: string; // status | member | group
  createdAt: string;
  from?: string | null;
  to?: string | null;
  source?: string | null;
  itemTitle?: string | null;
  itemNumber?: number | null;
  action?: string | null; // member:join/leave;group:renamed/dates_changed/parent_changed/closure
  reason?: string | null; // 进出原因;空=存量/不标注
  actor?: string | null; // 操作人显示名;空=系统/存量
};

const PAGE_SIZE = 50;

/** 文案外置:source 中文标签(created=建组初始/action=动作/cascade=联动,SRS §3.1)。 */
const SOURCE_ZH: Record<string, string> = {
  created: "创建",
  action: "操作",
  cascade: "联动",
};

/** spec 0201(YPJ-329):reason 中文标签;来源/去向组名由后端解析进 from/to。YPJ-387 增三类加入原因。 */
const REASON_ZH: Record<string, string> = {
  disposition: "随组完成处置",
  manual: "手工指派",
  created: "新建直挂",
  reopen: "重开回组",
  board: "看板拉入",
  deleted: "删除移出",
  restore: "恢复回组",
};

/** YPJ-387(spec 0270):组级事件行文案。 */
function groupText(r: Row): string {
  switch (r.action) {
    case "renamed":
      return `组改名 · ${r.from ?? "—"} → ${r.to ?? "—"}`;
    case "dates_changed":
      return `起止变更 · ${r.from ?? "—"} → ${r.to ?? "—"}`;
    case "parent_changed":
      return `父组变更 · ${r.from ?? "顶层"} → ${r.to ?? "顶层"}`;
    case "closure":
      return `收尾 · 移出 ${r.from ?? "0"} 条 → ${r.to ?? "Backlog"}`;
    // spec 0315(YPJ-464):主题/容量变更留痕
    case "theme_changed":
      return `主题 · ${r.from ?? "未设"} → ${r.to ?? "未设"}`;
    case "capacity_changed":
      return `容量 · ${r.from ?? "未设"} → ${r.to ?? "未设"}`;
    default:
      return r.action ?? "组事件";
  }
}

/** spec 0201:member 行后缀——join 显「← 来自 X」+原因,leave 只显去向(to 空=回 Backlog);reason 空=存量/直挂行,无后缀。 */
function memberSuffix(r: Row): string {
  const reason = r.reason ? (REASON_ZH[r.reason] ?? r.reason) : "";
  if (!reason) return "";
  if (r.action === "leave") return ` · → ${r.to ?? "Backlog"} · ${reason}`;
  return `${r.from ? ` · ← 来自 ${r.from}` : ""} · ${reason}`;
}

/** spec 0314(YPJ-539):item 级工作时刻——开始/完成工作;带票号可回链详情。 */
function itemText(projectKey: string, r: Row): string {
  const code = r.itemNumber != null ? `${projectKey}-${r.itemNumber} ` : "";
  const when = r.action === "completed" ? "完成工作" : "开始工作";
  return `${code}${r.itemTitle ?? "—"} · ${when}`;
}

export function GroupHistoryLog({
  projectKey,
  groupId,
  ver,
}: {
  projectKey: string;
  groupId: string;
  ver: number;
}) {
  const [rows, setRows] = useState<Row[] | null>(null);
  const [visible, setVisible] = useState(PAGE_SIZE);
  useEffect(() => {
    let alive = true;
    setVisible(PAGE_SIZE);
    api<Row[]>(`/api/projects/${projectKey}/groups/${groupId}/timeline`)
      .then((r) => {
        if (alive) setRows(r);
      })
      .catch(() => {
        if (alive) setRows([]); // 取数失败按空态兜底,不阻塞页面
      });
    return () => {
      alive = false;
    };
  }, [projectKey, groupId, ver]);
  const all = rows ?? [];
  const shown = all.slice(0, visible);
  return (
    <Box sx={{ mt: 3 }}>
      <Typography variant="h6" gutterBottom>
        时间线
      </Typography>
      <Stack spacing={0.5}>
        {shown.map((r) => (
          <Typography
            key={`${r.objectId}-${r.action ?? r.kind}`}
            variant="caption"
            color="text.secondary"
          >
            {fmtDateTime(r.createdAt)} · {r.actor ?? "系统"} ·{" "}
            {r.kind === "member"
              ? `成员 · ${r.action === "leave" ? "−" : "+"} ${
                  r.itemNumber != null ? `${projectKey}-${r.itemNumber} ` : ""
                }${r.itemTitle ?? "—"}${memberSuffix(r)}`
              : r.kind === "group"
                ? groupText(r)
                : r.kind === "item"
                  ? itemText(projectKey, r)
                  : r.to
                    ? `${SOURCE_ZH[r.source ?? ""] ?? r.source} · ${r.from ?? "—"} → ${r.to}`
                    : (SOURCE_ZH[r.source ?? ""] ?? r.source ?? "")}
          </Typography>
        ))}
        {all.length > shown.length && (
          <Box>
            <Button
              size="small"
              onClick={() => setVisible((v) => v + PAGE_SIZE)}
            >
              加载更多({all.length - shown.length})
            </Button>
          </Box>
        )}
        {rows !== null && rows.length === 0 && (
          <Typography variant="caption" color="text.secondary">
            暂无记录
          </Typography>
        )}
      </Stack>
    </Box>
  );
}
