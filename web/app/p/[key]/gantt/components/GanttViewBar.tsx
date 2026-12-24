"use client";

import { Button, Stack } from "@mui/material";
import { Dropdown } from "@/components/Dropdown";
import { t } from "@/lib/texts";

/** YPJ-228(spec 0419):甘特视图下拉 + 保存/另存/删除(表格 YPJ-127 同构;只列 kind=gantt,过滤在 page)。 */
export default function GanttViewBar({
  views,
  selectedView,
  onViewChange,
  onSave,
  onSaveAs,
  onDelete,
}: {
  views: { viewId: string; name: string }[];
  selectedView: string | null;
  onViewChange: (viewId: string | null) => void;
  onSave: () => void;
  onSaveAs: () => void;
  onDelete: () => void;
}) {
  return (
    <Stack direction="row" spacing={0.5} alignItems="center">
      <Dropdown
        ariaLabel="视图"
        size="small"
        value={selectedView ?? ""}
        onChange={(v) => onViewChange(v || null)}
        sx={{ minWidth: 120 }}
        options={[
          { value: "", label: t.view.defaultView },
          ...views.map((v) => ({ value: v.viewId, label: v.name })),
        ]}
      />
      <Button
        size="small"
        variant="outlined"
        data-testid="gantt-view-save"
        onClick={onSave}
      >
        {t.view.save}
      </Button>
      <Button
        size="small"
        variant="outlined"
        data-testid="gantt-view-save-as"
        onClick={onSaveAs}
      >
        {t.view.saveAs}
      </Button>
      {selectedView && (
        <Button
          size="small"
          variant="outlined"
          color="error"
          data-testid="gantt-view-delete"
          onClick={onDelete}
        >
          {t.view.delete}
        </Button>
      )}
    </Stack>
  );
}
