"use client";

// YPJ-518(spec 0302 §1.1 / SRS §6.4 Q-D):无预估的抽屉条目拖入 → 收预估后落位;
// 取消(拒绝)= 零 PATCH,条留抽屉(0302 §2.3 真值表)。
import { useEffect, useState } from "react";
import {
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from "@mui/material";
import { EstimateField } from "@/components/EstimateField";
import type { EstimateScale } from "@/lib/estimate";
import { t } from "@/lib/texts";

export function EstimatePromptDialog({
  open,
  scales,
  required,
  itemLabel,
  onCancel,
  onConfirm,
}: {
  open: boolean;
  scales: EstimateScale[];
  /** 项目是否强制预估(EstimateField 同语义;本弹窗恒必填,此处只透传) */
  required: boolean;
  /** 被拖条目「编号 标题」,让用户知道在给谁填 */
  itemLabel: string;
  onCancel: () => void;
  onConfirm: (value: string, unit: string) => void;
}) {
  const [value, setValue] = useState("");
  const [unit, setUnit] = useState("");
  // 每次打开重置:上一次填了又取消的残值不得漏进下一张(同 state 复用)
  useEffect(() => {
    if (open) {
      setValue("");
      setUnit("");
    }
  }, [open]);
  const valid = value.trim() !== "" && unit !== "" && Number(value) > 0;

  return (
    <Dialog
      open={open}
      onClose={onCancel}
      data-testid="calendar-estimate-prompt"
      fullWidth
      maxWidth="xs"
    >
      <DialogTitle>{t.calendar.estPromptTitle}</DialogTitle>
      <DialogContent>
        <Stack spacing={1}>
          <Typography variant="body2" noWrap title={itemLabel}>
            {itemLabel}
          </Typography>
          <Typography variant="caption" color="text.secondary">
            {t.calendar.estPromptHint}
          </Typography>
          <EstimateField
            scales={scales}
            required={required}
            value={value}
            unit={unit}
            onChange={(v, u) => {
              setValue(v);
              setUnit(u);
            }}
          />
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onCancel} data-testid="calendar-estimate-cancel">
          {t.calendar.estPromptCancel}
        </Button>
        <Button
          variant="contained"
          disabled={!valid}
          onClick={() => onConfirm(value, unit)}
          data-testid="calendar-estimate-confirm"
        >
          {t.calendar.estPromptConfirm}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
