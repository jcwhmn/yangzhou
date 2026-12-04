"use client";

import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControlLabel,
  Radio,
  RadioGroup,
  Stack,
  Typography,
} from "@mui/material";
import { useEffect, useState } from "react";
import { t } from "@/lib/texts";

export type CarryOver = "to-new" | "to-backlog" | "keep";

export type RolloverInfo = {
  /** 进行中同型组名(>1 = 历史脏态,后端同策略逐个收尾) */
  names: string[];
  /** 旧组未完成 item 数;null = 计数加载中(确认按钮禁用) */
  unfinished: number | null;
  finished: number | null;
};

/** 0237(YPJ-116):一键开始并收尾——存在进行中同型组时的预览确认;去向 radio 默认移入新组,确认上行 {closeActive, carryOver}。 */
export function RolloverDialog({
  info,
  typeName,
  newSprintName,
  busy,
  onClose,
  onConfirm,
}: {
  info: RolloverInfo | null;
  typeName: string | null;
  newSprintName: string;
  busy: boolean;
  onClose: () => void;
  onConfirm: (carryOver: CarryOver) => void;
}) {
  const [carry, setCarry] = useState<CarryOver>("to-new");
  // 每次打开重置默认去向,避免上次选择残留
  useEffect(() => {
    if (info !== null) setCarry("to-new");
  }, [info]);
  const tn = typeName ?? "";
  return (
    <Dialog open={info !== null} onClose={onClose} maxWidth="sm" fullWidth>
      <DialogTitle>
        {t.sprintPage.rolloverTitle.replace("{name}", newSprintName)}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={1}>
          <Typography variant="body1">
            {t.sprintPage.rolloverIntro
              .replace("{type}", tn)
              .replace("{names}", info?.names.join("、") ?? "")}
          </Typography>
          {info && (
            <Typography variant="body2" color="text.secondary">
              {t.sprintPage.rolloverCounts
                .replace("{unfinished}", String(info.unfinished ?? "…"))
                .replace("{finished}", String(info.finished ?? "…"))}
            </Typography>
          )}
          <Typography sx={{ fontWeight: 600 }}>
            {t.sprintPage.rolloverOldClose.replace("{type}", tn)}
          </Typography>
          <RadioGroup
            value={carry}
            onChange={(e) => setCarry(e.target.value as CarryOver)}
          >
            <FormControlLabel
              value="to-new"
              control={<Radio />}
              label={t.sprintPage.rolloverToNew
                .replace("{type}", tn)
                .replace("{name}", newSprintName)}
            />
            <FormControlLabel
              value="to-backlog"
              control={<Radio />}
              label={t.sprintPage.rolloverToBacklog}
            />
            <FormControlLabel
              value="keep"
              control={<Radio />}
              label={t.sprintPage.rolloverKeep.replace("{type}", tn)}
            />
          </RadioGroup>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={busy}>
          {t.sprintPage.rolloverCancel}
        </Button>
        <Button
          variant="contained"
          disabled={busy || info === null || info.unfinished === null}
          onClick={() => onConfirm(carry)}
        >
          {t.sprintPage.rolloverConfirm}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
