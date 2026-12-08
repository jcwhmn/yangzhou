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
import type { CarryOver, RolloverMode } from "@/lib/sprints";

export type { CarryOver };

export type RolloverInfo = {
  /** 进行中同型组名(>1 = 历史脏态,后端同策略逐个收尾) */
  names: string[];
  /** 旧组未完成 item 数;null = 计数加载中(确认按钮禁用) */
  unfinished: number | null;
  finished: number | null;
};

/** 0237(YPJ-116)+0264(YPJ-397):存在进行中同型组时的预览确认;方式=收尾并迁移(默认)/并行开启。
 *  收尾上行 {closeActive:true, carryOver};并行上行 {closeActive:false}(无迁移)。 */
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
  onConfirm: (mode: RolloverMode, carryOver: CarryOver) => void;
}) {
  const [mode, setMode] = useState<RolloverMode>("rollover");
  const [carry, setCarry] = useState<CarryOver>("to-new");
  // 每次打开重置默认方式/去向,避免上次选择残留
  useEffect(() => {
    if (info !== null) {
      setMode("rollover");
      setCarry("to-new");
    }
  }, [info]);
  const tn = typeName ?? "";
  const parallel = mode === "parallel";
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
            {t.sprintPage.rolloverModeTitle}
          </Typography>
          <RadioGroup
            value={mode}
            onChange={(e) => setMode(e.target.value as RolloverMode)}
          >
            <FormControlLabel
              value="rollover"
              control={<Radio />}
              label={t.sprintPage.rolloverModeRollover.replace("{type}", tn)}
            />
            <FormControlLabel
              value="parallel"
              control={<Radio />}
              label={t.sprintPage.rolloverModeParallel.replace("{type}", tn)}
            />
          </RadioGroup>
          {parallel ? (
            <Typography variant="body2" color="text.secondary">
              {t.sprintPage.rolloverParallelNote.replace("{type}", tn)}
            </Typography>
          ) : (
            <>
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
            </>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose} disabled={busy}>
          {t.sprintPage.rolloverCancel}
        </Button>
        <Button
          variant="contained"
          disabled={busy || info === null || info.unfinished === null}
          onClick={() => onConfirm(mode, carry)}
        >
          {parallel
            ? t.sprintPage.rolloverParallelConfirm
            : t.sprintPage.rolloverConfirm}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
