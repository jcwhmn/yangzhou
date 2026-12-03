import { defineConfig } from "vitest/config";
import { fileURLToPath } from "node:url";

// YPJ-337(spec 0212):前端单测 runner,lib 纯逻辑。
// YPJ-338(spec 0213):扩 hooks 行为(页面数据球,renderHook + mock @/lib/api)。
export default defineConfig({
  // tsconfig 的 "jsx": "preserve" 只给 Next 的 SWC 用;Vite(oxc)需显式 automatic,否则 .tsx 解析失败(YPJ-351)
  oxc: { jsx: { runtime: "automatic", importSource: "react" } },
  // tsconfig 的 "@/*" 只给 Next/tsc 用,Vite 需显式映射(YPJ-338)
  resolve: {
    alias: { "@": fileURLToPath(new URL(".", import.meta.url)) },
  },
  test: {
    environment: "jsdom",
    include: [
      "lib/**/*.test.ts",
      "app/**/*.test.ts",
      "app/**/*.test.tsx",
      "components/**/*.test.tsx",
    ],
    setupFiles: ["./test-setup.ts"],
    // YPJ-339(spec 0214):json 报告供比例门禁读 numTotalTests(与默认报告并存,不重跑测试)
    reporters: [
      "default",
      ["json", { outputFile: "coverage/vitest-report.json" }],
    ],
    coverage: {
      provider: "v8",
      // 只统计有断言的模块;api/store/tokens/组件按切片逐步纳入
      include: [
        "lib/estimate.ts",
        "lib/dates.ts",
        "lib/closeReason.ts",
        "lib/roles.ts",
        "lib/groupWorkflow.ts",
        "lib/sprints.ts",
        // YPJ-338 S7a:9 个页面数据 hook(方括号目录按字面写法,避免 glob 字符类误解析)
        "app/p/[[]key[]]/hooks/useBoardData.ts",
        "app/p/[[]key[]]/sprint/[[]id[]]/hooks/useSprintData.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useItemComments.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useItemChecklist.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useItemDependencies.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useItemRelease.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useItemNav.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useItemTime.ts",
        "app/p/[[]key[]]/i/[[]itemId[]]/hooks/useSubitems.ts",
        // YPJ-347(spec 0215):甘特纯派生(时间计算/包络/状态色)
        "app/p/[[]key[]]/gantt/utils/timeCalculations.ts",
        "app/p/[[]key[]]/gantt/hooks/useEnvelope.ts",
        "app/p/[[]key[]]/gantt/statusTint.ts",
        // YPJ-348(spec 0216):表格 shared(排序/搜索/列序/localStorage)+ 看板 assignee 谓词
        "app/p/[[]key[]]/table/shared.ts",
        "app/p/[[]key[]]/filter.ts",
        // YPJ-349(spec 0217):api 请求层 + 3 个模块级 store + tokens/back
        "lib/api.ts",
        "lib/back.ts",
        "lib/tokens.ts",
        "lib/connection-store.ts",
        "lib/me-store.ts",
        "lib/notifications-store.ts",
        // YPJ-356(spec 0218):甘特数据球 + 视口交互 hook
        "app/p/[[]key[]]/gantt/hooks/useGanttData.ts",
        "app/p/[[]key[]]/gantt/hooks/useGanttInteraction.ts",
        // YPJ-357(spec 0219):甘特时间轴(轴范围/刻度/缩放视点)
        "app/p/[[]key[]]/gantt/hooks/useTimelineScale.ts",
        // YPJ-351(spec 0221):组件单测第一批
        "app/p/[[]key[]]/table/components/ViewNameDialog.tsx",
        // YPJ-352(spec 0222):6 大设置面板
        "components/GroupTypesPanel.tsx",
        "components/WorkflowEditor.tsx",
        "components/ProjectSettingsPanel.tsx",
        "components/ProjectMembersPanel.tsx",
        "components/GithubSettingsPanel.tsx",
        "components/ItemTypePanel.tsx",
        "components/Dropdown.tsx",
        "components/AssignPopover.tsx",
        "components/DateInput.tsx",
        // YPJ-353(spec 0223):详情 16 组件 + table/gantt 组件
        "app/p/[[]key[]]/i/[[]itemId[]]/components/ItemSidebar.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/TimeLogTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/GithubTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/CreateBranchDialog.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/DependenciesTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/DependencyAddForm.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/SubitemsBlock.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/LabelsSection.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/RequirementsDialog.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/AttrEditor.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/CommentsTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/ItemHeader.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/ActivityTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/RequirementsTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/FeasibilityTab.tsx",
        "app/p/[[]key[]]/i/[[]itemId[]]/components/AttributesTab.tsx",
        "app/p/[[]key[]]/table/components/ItemsTable.tsx",
        "app/p/[[]key[]]/table/components/TableFilterBar.tsx",
        "app/p/[[]key[]]/table/components/TableToolbar.tsx",
        "app/p/[[]key[]]/gantt/components/TitleColumn.tsx",
        "app/p/[[]key[]]/gantt/components/MilestoneLines.tsx",
        "app/p/[[]key[]]/gantt/components/PlanBar.tsx",
        "app/p/[[]key[]]/gantt/components/ActualBar.tsx",
        "app/p/[[]key[]]/gantt/components/SummaryBar.tsx",
        "app/p/[[]key[]]/gantt/components/ProgressOverlay.tsx",
        "app/p/[[]key[]]/gantt/components/OffsetBadge.tsx",
        "app/p/[[]key[]]/gantt/components/TodayLine.tsx",
        "app/p/[[]key[]]/gantt/components/GridLines.tsx",
        "app/p/[[]key[]]/gantt/components/HoverCard.tsx",
        "app/p/[[]key[]]/gantt/components/LegendPopover.tsx",
        "app/p/[[]key[]]/gantt/components/UnscheduledGroup.tsx",
        "app/p/[[]key[]]/gantt/components/TimelineHeader.tsx",
      ],
      reporter: ["text-summary", "json-summary"],
      reportsDirectory: "./coverage",
    },
  },
});
