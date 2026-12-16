"use client";

import { useState } from "react";
import {
  Box,
  Button,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { t } from "@/lib/texts";
import { EstimateScale, estimateText } from "@/lib/estimate";

/**
 * YPJ-186(spec 0128):预估输入——档位下拉+自定义。
 * 表单态约定:value/unit 成对存字符串,双双空串=未填(交后端三态);选档=写该档 value+unit 快照。
 * 自定义值非法(空/≤0)在 value 输入框红框标示,由父级禁保存;required 项目隐藏清除按钮。
 */
export function EstimateField({
  scales,
  required,
  value,
  unit,
  onChange,
  size = "small",
  disabled = false,
  emptyHint,
}: {
  scales: EstimateScale[];
  required: boolean;
  value: string; // "" = 未填
  unit: string; // "" = 未填
  onChange: (value: string, unit: string) => void;
  size?: "small" | "medium";
  disabled?: boolean; // YPJ-310:保存→回填期间外层锁
  /** YPJ-264(spec 0198):未填时闭合态灰字提示(缺省链值);不传 = 行为与旧版一致 */
  emptyHint?: string;
}) {
  // YPJ-244(spec 0151):unit 非空也算自定义态——未填直接选「自定义」时数值框才出现(原判定 value!=="" 导致无档位项目无法录预估,台账 A31)
  // YPJ-507 走查实锤:当前值恰为档位时选「自定义」,custom 判定恒 false → 输入框永不出现。
  // 显式 customMode 承接菜单选择动作(与值无关),选档/清除时退出。
  const [customMode, setCustomMode] = useState(false);
  const custom =
    customMode ||
    ((value !== "" || unit !== "") &&
      !scales.some((s) => String(s.value) === value && s.unit === unit));
  const selectValue =
    value === "" && !customMode ? "" : custom ? "__custom" : `${value}|${unit}`;
  const invalid = custom && (value === "" || Number(value) <= 0);

  function pick(v: string) {
    if (v === "") {
      setCustomMode(false);
      return onChange("", "");
    }
    if (v === "__custom") {
      setCustomMode(true);
      return onChange(value || "", unit || "hour");
    }
    setCustomMode(false);
    const hit = scales.find((s) => `${s.value}|${s.unit}` === v);
    if (hit) return onChange(String(hit.value), hit.unit);
  }

  return (
    <Stack
      direction="row"
      spacing={1}
      alignItems="center"
      sx={{ flexWrap: "wrap" }}
    >
      <TextField
        select
        label={t.estimate.label}
        size={size}
        value={selectValue}
        disabled={disabled}
        onChange={(e) => pick(e.target.value)}
        sx={{ minWidth: 150 }}
        SelectProps={
          emptyHint
            ? {
                // YPJ-264(spec 0198):未填时闭合态显灰字缺省提示;菜单项/选中档位的渲染手动镜像默认行为
                displayEmpty: true,
                renderValue: (v) => {
                  const val = String(v);
                  if (val === "")
                    return (
                      <Box component="span" sx={{ color: "text.secondary" }}>
                        {emptyHint}
                      </Box>
                    );
                  if (val === "__custom") return t.estimate.custom;
                  const [sv, su] = val.split("|");
                  const hit = scales.find(
                    (s) => String(s.value) === sv && s.unit === su,
                  );
                  return hit
                    ? `${hit.label}(${estimateText(hit.value, hit.unit)})`
                    : val;
                },
              }
            : undefined
        }
      >
        <MenuItem value="" disabled={required}>
          —
        </MenuItem>
        {scales.map((s) => (
          <MenuItem key={s.key} value={`${s.value}|${s.unit}`}>
            {`${s.label}(${estimateText(s.value, s.unit)})`}
          </MenuItem>
        ))}
        <MenuItem value="__custom">{t.estimate.custom}</MenuItem>
      </TextField>
      {custom && (
        <>
          <TextField
            label={t.estimate.valueLabel}
            size={size}
            type="number"
            value={value}
            disabled={disabled}
            error={invalid}
            onChange={(e) => onChange(e.target.value, unit)}
            sx={{ width: 90 }}
          />
          <TextField
            select
            label={t.estimate.unitLabel}
            size={size}
            value={unit || "hour"}
            disabled={disabled}
            onChange={(e) => onChange(value, e.target.value)}
            sx={{ width: 90 }}
          >
            {Object.entries(t.estimate.units).map(([k, v]) => (
              <MenuItem key={k} value={k}>
                {v}
              </MenuItem>
            ))}
          </TextField>
        </>
      )}
      {(value !== "" || unit !== "") && !required && (
        <Button size="small" onClick={() => onChange("", "")}>
          {t.estimate.clear}
        </Button>
      )}
      {required && value === "" && (
        <Typography variant="caption" color="warning.main">
          {t.estimate.requiredHint}
        </Typography>
      )}
    </Stack>
  );
}
