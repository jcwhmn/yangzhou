"use client";

import { useState } from "react";
import dynamic from "next/dynamic";
import {
  Skeleton,
  Stack,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from "@mui/material";
import { t } from "@/lib/texts";
import { ChartBy } from "./ChartBy";
import { type Burndown, type Item } from "../types";

// YPJ-577(spec 0340 §2.4):x-charts 懒加载
const LineChart = dynamic(
  () => import("@mui/x-charts/LineChart").then((m) => m.LineChart),
  { ssr: false, loading: () => <Skeleton variant="rounded" height={280} /> },
);

/** SprintChartSection(YPJ-252 spec 0155 拍板 3;YPJ-582 S2 spec 0348 起燃尽由组页聚合带回,本组件不再自拉) */
export function SprintChartSection({
  burndown,
  items,
  statusOrder,
}: {
  /** 聚合带回的燃尽;null = 组无起止日期(渲染空态,不再打会 400 的 /metrics/burndown) */
  burndown: Burndown | null;
  items: Item[] | null;
  statusOrder: string[];
}) {
  // YPJ-73:图表视图切换(燃専数据不足时显示空态而非整块消失)
  const [chartView, setChartView] = useState<
    "burndown" | "byStatus" | "byAssignee"
  >("burndown");

  return (
    <>
      <Stack direction="row" justifyContent="flex-end" sx={{ mb: 1 }}>
        <ToggleButtonGroup
          size="small"
          exclusive
          value={chartView}
          onChange={(_, v) => v && setChartView(v)}
        >
          <ToggleButton value="burndown">
            {t.sprintCharts.burndown}
          </ToggleButton>
          <ToggleButton value="byStatus">
            {t.sprintCharts.byStatus}
          </ToggleButton>
          <ToggleButton value="byAssignee">
            {t.sprintCharts.byAssignee}
          </ToggleButton>
        </ToggleButtonGroup>
      </Stack>
      {chartView === "burndown" &&
        (burndown && burndown.actual.length > 1 ? (
          <LineChart
            height={260}
            xAxis={[
              {
                scaleType: "time",
                data: burndown.actual.map((p) => new Date(p.date)),
              },
            ]}
            series={[
              {
                label: t.flow.remaining,
                data: burndown.actual.map((p) => p.remaining),
                showMark: false,
              },
              {
                label: t.flow.ideal,
                data: burndown.ideal.map((p) => p.remaining),
                showMark: false,
              },
            ]}
            sx={{ mb: 2 }}
          />
        ) : (
          <Typography
            variant="caption"
            color="text.secondary"
            sx={{ display: "block", mb: 2 }}
          >
            {t.sprintCharts.burndownEmpty}
          </Typography>
        ))}
      {chartView !== "burndown" && items !== null && items.length > 0 && (
        <ChartBy
          view={chartView}
          items={items}
          statusOrder={statusOrder}
          sx={{ mb: 2 }}
        />
      )}
    </>
  );
}
