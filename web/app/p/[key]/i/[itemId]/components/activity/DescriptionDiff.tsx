"use client";

// spec 0402(YPJ-634):description_changed 折叠 diff + 恢复此版本。
// 恢复 = 用该条 oldValue 走正常 PATCH(父级 onRestore),后端自然落新 description_changed;零新端点。
import { useState } from "react";
import { Box, Button, Typography } from "@mui/material";
import { lineDiff } from "@/lib/diffLines";
import { t } from "@/lib/texts";
import type { Activity } from "../../types";

export function DescriptionDiff({
  entry,
  onRestore,
}: {
  entry: Activity;
  /** PATCH description=oldValue 成功后由父级 reload;失败时抛错由本组件红字提示 */
  onRestore: (md: string) => Promise<void>;
}) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const oldText = entry.oldValue ?? "";
  const diff = lineDiff(oldText, entry.newValue ?? "");
  return (
    <Box>
      <Typography
        variant="caption"
        color="text.secondary"
        sx={{ cursor: "pointer", userSelect: "none" }}
        onClick={() => setOpen((v) => !v)}
      >
        {t.activity.diffSummary(diff.added, diff.removed)}
        {open ? " ▾" : " ▸"}
      </Typography>
      {open && (
        <>
          <Box
            data-testid="description-diff"
            sx={{
              mt: 0.5,
              fontFamily: "monospace",
              fontSize: "caption.fontSize",
              border: 1,
              borderColor: "divider",
              borderRadius: 1,
              p: 1,
              whiteSpace: "pre-wrap",
              wordBreak: "break-word",
            }}
          >
            {oldText === "" && (
              <Typography variant="caption" color="text.secondary">
                {t.activity.diffEmptyBefore}
              </Typography>
            )}
            {diff.lines.map((l, idx) => (
              <Box
                key={idx}
                sx={{
                  bgcolor:
                    l.type === "add"
                      ? "success.light"
                      : l.type === "del"
                        ? "error.light"
                        : "transparent",
                  color: l.type === "same" ? "text.secondary" : "text.primary",
                  px: 0.5,
                }}
              >
                {l.text === "" ? "\u00A0" : l.text}
              </Box>
            ))}
          </Box>
          {/* YPJ-653(spec 0410):恢复按钮只在展开后出现——折叠态不出入口,避免每条描述变更都挂一个按钮 */}
          <Box sx={{ mt: 1 }}>
            <Button
              size="small"
              disabled={busy}
              onClick={() => {
                if (!confirm(t.activity.restoreConfirm)) return;
                setBusy(true);
                setError(false);
                onRestore(oldText)
                  .catch(() => setError(true))
                  .finally(() => setBusy(false));
              }}
            >
              {busy ? t.activity.restoreBusy : t.activity.restoreBefore}
            </Button>
            {error && (
              <Typography variant="caption" color="error" sx={{ ml: 1 }}>
                {t.activity.restoreFailed}
              </Typography>
            )}
          </Box>
        </>
      )}
    </Box>
  );
}
