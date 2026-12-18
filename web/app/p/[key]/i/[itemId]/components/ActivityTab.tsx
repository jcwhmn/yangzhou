"use client";

// spec 0271(YPJ-388):前端分页(首屏 50,加载更多),后端仍全量——同组时间线 spec 0270 写法。
import { useEffect, useState } from "react";
import {
  Box,
  Button,
  IconButton,
  Stack,
  Tooltip,
  Typography,
} from "@mui/material";
import RefreshIcon from "@mui/icons-material/Refresh";
import { t } from "@/lib/texts";
import { activityLabel, activityReason, type Activity } from "../types";

const PAGE_SIZE = 50;

/** ActivityTab(YPJ-251 自 page.tsx 搬出,零语义变化;YPJ-488/spec 0341 加刷新按钮) */
export function ActivityTab({
  activity,
  onRefresh,
  refreshing = false,
  memberNames,
}: {
  activity: Activity[];
  /** YPJ-488:整页 re-fetch(复用 page.tsx 的 load()) */
  onRefresh: () => void;
  refreshing?: boolean;
  memberNames: Map<string, string>;
}) {
  const [visible, setVisible] = useState(PAGE_SIZE);
  // 数据重载(保存后 re-fetch)回第一页;连续「加载更多」不改 activity,不受影响
  useEffect(() => {
    setVisible(PAGE_SIZE);
  }, [activity]);
  const shown = activity.slice(0, visible);
  return (
    <Box sx={{ mt: 3 }}>
      <Stack direction="row" alignItems="center" sx={{ mb: 1 }}>
        <Typography variant="h6" sx={{ flex: 1 }}>
          活动日志
        </Typography>
        {/* YPJ-488(spec 0341):与看板头同范式(RefreshIcon + t.board.refresh 作 aria-label,不加 Tooltip) */}
        <IconButton
          size="small"
          aria-label={t.board.refresh}
          disabled={refreshing}
          onClick={onRefresh}
        >
          <RefreshIcon fontSize="small" />
        </IconButton>
      </Stack>

      {activity.length === 0 && (
        <Typography variant="caption" color="text.secondary">
          暂无活动
        </Typography>
      )}

      <Stack spacing={0.5}>
        {shown.map((a) => (
          <Typography key={a.objectId} variant="caption" color="text.secondary">
            {new Date(a.createdAt).toLocaleString("zh-CN")} ·{" "}
            {a.actorMemberId == null
              ? "GitHub"
              : (memberNames.get(String(a.actorMemberId)) ?? "未知成员")}{" "}
            · {activityLabel[a.kind] ?? a.kind}
            {a.oldValue || a.newValue
              ? `: ${a.oldValue ?? ""} → ${a.newValue ?? ""}`
              : ""}
            {a.reason ? `(${activityReason[a.reason] ?? a.reason})` : ""}
          </Typography>
        ))}
        {activity.length > shown.length && (
          <Box>
            <Button
              size="small"
              onClick={() => setVisible((v) => v + PAGE_SIZE)}
            >
              加载更多({activity.length - shown.length})
            </Button>
          </Box>
        )}
      </Stack>
    </Box>
  );
}
