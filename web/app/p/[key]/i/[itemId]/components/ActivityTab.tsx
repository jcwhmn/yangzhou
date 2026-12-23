"use client";

// spec 0271(YPJ-388):前端分页(首屏 50,加载更多),后端仍全量——同组时间线 spec 0270 写法。
import { useEffect, useState } from "react";
import { Box, Button, Stack, Typography } from "@mui/material";
import { activityLabel, activityReason, type Activity } from "../types";
import { DescriptionDiff } from "./activity/DescriptionDiff";

const PAGE_SIZE = 50;

/** ActivityTab(YPJ-251 自 page.tsx 搬出,零语义变化;YPJ-488/spec 0341 加空态,刷新按钮在页头 ItemHeader)
 *  spec 0402(YPJ-634):description_changed 折叠 diff + 恢复此版本,不再内联全文(最长 5.6k 刷屏);其他 kind 不变 */
export function ActivityTab({
  activity,
  memberNames,
  onRestore,
}: {
  activity: Activity[];
  memberNames: Map<string, string>;
  /** 仅 description_changed 用:PATCH description=oldValue 后 reload */
  onRestore: (md: string) => Promise<void>;
}) {
  const [visible, setVisible] = useState(PAGE_SIZE);
  // 数据重载(保存后 re-fetch)回第一页;连续「加载更多」不改 activity,不受影响
  useEffect(() => {
    setVisible(PAGE_SIZE);
  }, [activity]);
  const shown = activity.slice(0, visible);
  return (
    <Box sx={{ mt: 3 }}>
      <Typography variant="h6" gutterBottom>
        活动日志
      </Typography>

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
            {a.kind === "description_changed" ? (
              <DescriptionDiff entry={a} onRestore={onRestore} />
            ) : a.oldValue || a.newValue ? (
              `: ${a.oldValue ?? ""} → ${a.newValue ?? ""}`
            ) : (
              ""
            )}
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
