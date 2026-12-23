"use client";

import { useRef, useState } from "react";
import { Alert, Button, Stack, Typography } from "@mui/material";

import { attachmentRefUrl } from "@/lib/attachmentRefs";
import { t } from "@/lib/texts";

import type { AttachmentDto } from "../types";

function sizeLabel(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
  if (bytes >= 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${bytes} B`;
}

/** YPJ-500 S1:item 级附件 tab(上传 presign 直传/下载/删除;数据自 useItemAttachments 上行) */
export function AttachmentsTab({
  attachments,
  itemId,
  onUpload,
  onRemove,
  onDownload,
}: {
  attachments: AttachmentDto[];
  /** YPJ-515(spec 0324):复制规范引用 URL 用 */
  itemId: string;
  onUpload: (file: File) => Promise<unknown>;
  onRemove: (attachmentId: string) => Promise<void>;
  onDownload: (attachmentId: string) => Promise<string>;
}) {
  const fileInput = useRef<HTMLInputElement>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const showError = (e: unknown) =>
    setError(e instanceof Error ? e.message : String(e));

  const handleFiles = async (files: FileList | null) => {
    if (!files || files.length === 0) return;
    setBusy(true);
    setError("");
    try {
      for (const file of Array.from(files)) {
        // YPJ-563(spec 0327):0 字节前置拦截,不发起请求
        if (file.size === 0) {
          showError(new Error(t.item.attachmentEmptyFile));
          continue;
        }
        await onUpload(file);
      }
    } catch (e) {
      showError(e);
    } finally {
      setBusy(false);
    }
  };

  const handleDownload = async (a: AttachmentDto) => {
    try {
      window.open(await onDownload(a.attachmentId), "_blank");
    } catch (e) {
      showError(e);
    }
  };

  const handleRemove = async (a: AttachmentDto) => {
    if (!window.confirm(t.item.attachmentsDeleteConfirm(a.filename))) return;
    try {
      await onRemove(a.attachmentId);
    } catch (e) {
      showError(e);
    }
  };

  return (
    <>
      <Typography variant="h6" sx={{ mb: 1 }}>
        {t.item.attachmentsTitle}
      </Typography>

      {error && (
        <Alert severity="error" sx={{ mb: 1 }} onClose={() => setError("")}>
          {error}
        </Alert>
      )}

      <Stack spacing={1}>
        {attachments.map((a) => (
          <Stack
            key={a.attachmentId}
            data-testid="attachment-row"
            direction="row"
            alignItems="center"
            spacing={1}
            sx={{
              p: 1.5,
              bgcolor: "background.paper",
              borderRadius: 1,
              border: "1px solid",
              borderColor: "divider",
            }}
          >
            <Typography variant="body2" sx={{ flex: 1 }}>
              {a.filename}({sizeLabel(a.sizeBytes)})
            </Typography>
            <Button
              size="small"
              onClick={() =>
                void navigator.clipboard.writeText(
                  attachmentRefUrl(itemId, a.attachmentId),
                )
              }
            >
              {t.item.attachmentsCopyLink}
            </Button>
            <Button size="small" onClick={() => void handleDownload(a)}>
              {t.item.attachmentsDownload}
            </Button>
            <Button
              size="small"
              color="error"
              onClick={() => void handleRemove(a)}
            >
              {t.item.attachmentsDelete}
            </Button>
          </Stack>
        ))}
        {attachments.length === 0 && (
          <Typography variant="body2" color="text.secondary">
            {t.item.attachmentsEmpty}
          </Typography>
        )}
      </Stack>

      <input
        ref={fileInput}
        type="file"
        multiple
        hidden
        data-testid="attachments-file-input"
        onChange={(e) => {
          void handleFiles(e.target.files);
          e.target.value = "";
        }}
      />
      <Button
        variant="outlined"
        sx={{ mt: 1 }}
        disabled={busy}
        onClick={() => fileInput.current?.click()}
      >
        {t.item.attachmentsUpload}
      </Button>
    </>
  );
}
