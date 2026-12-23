"use client";

// spec 0402(YPJ-634):description_changed 折叠 diff + 恢复此版本。
// 恢复 = 用该条 oldValue 走正常 PATCH(父级 onRestore),后端自然落新 description_changed;零新端点。
import { useState } from "react";
import { Box, Button, Typography } from "@mui/material";
import { lineDiff } from "@/lib/diffLines";
import type { Activity } from "../types";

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
        描述已修改(+{diff.added} −{diff.removed} 行){open ? " ▾" : " ▸"}
      </Typography>
      {open && (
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
              (此版本之前为空)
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
      )}
      <Box sx={{ mt: 0.5 }}>
        <Button
          size="small"
          disabled={busy}
          onClick={() => {
            if (
              !confirm("恢复到此版本?当前未保存的描述编辑将被覆盖")
            )
              return;
            setBusy(true);
            setError(false);
            onRestore(oldText)
              .catch(() => setError(true))
              .finally(() => setBusy(false));
          }}
        >
          {busy ? "恢复中…" : "恢复此版本"}
        </Button>
        {error && (
          <Typography variant="caption" color="error" sx={{ ml: 1 }}>
            恢复失败,请重试
          </Typography>
        )}
      </Box>
    </Box>
  );
}
