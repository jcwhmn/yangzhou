"use client";

import {
  Button,
  Checkbox,
  FormControlLabel,
  IconButton,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import RefreshIcon from "@mui/icons-material/Refresh";
import { createPortal } from "react-dom";
import { useProjectToolbarSlot } from "@/components/ProjectToolbar";
import { EstimateField } from "@/components/EstimateField";
import { Dropdown } from "@/components/Dropdown";
import { t } from "@/lib/texts";
import type { EstimateScale } from "@/lib/estimate";

/** 头部:标题+手刷+快速添加 portal(YPJ-187;表单态留 page,此处受控——提交/禁用逻辑随 onAddItem/loading 上行)。 */
export default function BoardHeader({
  projectKey,
  loading,
  estRequired,
  estScales,
  newTitle,
  onTitleChange,
  estValue,
  estUnit,
  onEstChange,
  container,
  onContainerChange,
  reporter,
  reporterOptions,
  onReporterChange,
  onAddItem,
  onRefresh,
}: {
  projectKey: string;
  loading: boolean;
  estRequired: boolean;
  estScales: EstimateScale[];
  newTitle: string;
  onTitleChange: (title: string) => void;
  estValue: string;
  estUnit: string;
  onEstChange: (value: string, unit: string) => void;
  container: boolean; // spec 0276(YPJ-421)
  onContainerChange: (v: boolean) => void;
  // spec 0290(YPJ-470):建票报告人(默认当前用户)
  reporter: string;
  reporterOptions: { value: string; label: string }[];
  onReporterChange: (v: string) => void;
  onAddItem: (e: React.FormEvent) => void;
  onRefresh: () => void;
}) {
  const { slotRef } = useProjectToolbarSlot();
  return (
    <Stack direction="row" spacing={2} alignItems="center" sx={{ mb: 2 }}>
      <Typography variant="h5">
        {String(projectKey).toUpperCase()} · 看板
      </Typography>
      <IconButton size="small" aria-label={t.board.refresh} onClick={onRefresh}>
        <RefreshIcon fontSize="small" />
      </IconButton>
      {/* YPJ-187:快速添加 portal 进统一顶栏;工时/收藏/设置在顶栏右簇 */}
      {slotRef.current &&
        createPortal(
          <Stack
            component="form"
            direction="row"
            spacing={1}
            onSubmit={onAddItem}
          >
            <TextField
              size="small"
              placeholder={t.board.addItem}
              value={newTitle}
              onChange={(e) => onTitleChange(e.target.value)}
            />
            <EstimateField
              scales={estScales}
              required={estRequired && !container}
              value={estValue}
              unit={estUnit}
              onChange={(v, u) => onEstChange(v, u)}
            />
            {estRequired && (
              <FormControlLabel
                control={
                  <Checkbox
                    checked={container}
                    onChange={(e) => onContainerChange(e.target.checked)}
                  />
                }
                label="父票"
                sx={{ typography: "caption" }}
              />
            )}
            <Dropdown
              placeholder={t.reporter.label}
              ariaLabel={t.reporter.label}
              size="small"
              value={reporter}
              onChange={onReporterChange}
              options={reporterOptions}
              sx={{ width: 140 }}
            />
            <Button
              type="submit"
              variant="outlined"
              disabled={
                loading ||
                (estUnit !== "" &&
                  (estValue === "" || Number(estValue) <= 0)) ||
                (estRequired && !container && estValue === "")
              }
            >
              {t.board.addItem}
            </Button>
          </Stack>,
          slotRef.current,
        )}
    </Stack>
  );
}
