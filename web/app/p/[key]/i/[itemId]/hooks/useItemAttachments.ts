// YPJ-500 S1:附件域状态与动作(同 useItemComments 范式;presign PUT 直传,字节不经后端)
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import type { AttachmentDto, AttachmentUploaded } from "../types";

export function useItemAttachments(itemId: string) {
  const [attachments, setAttachments] = useState<AttachmentDto[]>([]);

  useEffect(() => {
    if (!itemId) return;
    api<AttachmentDto[]>(`/api/items/${itemId}/attachments`)
      .then(setAttachments)
      .catch(() => {});
  }, [itemId]);

  const upload = useCallback(
    async (file: File) => {
      const contentType = file.type || "application/octet-stream";
      const reg = await api<AttachmentUploaded>(
        `/api/items/${itemId}/attachments`,
        {
          method: "POST",
          body: JSON.stringify({
            filename: file.name,
            contentType,
            sizeBytes: file.size,
          }),
        },
      );
      // presign 直传走裸 fetch:api() 会注入 Authorization/JSON 头,可能破坏预签签名
      const res = await fetch(reg.uploadUrl, {
        method: "PUT",
        body: file,
        headers: { "Content-Type": contentType },
      });
      if (!res.ok) throw new Error(`上传失败(${res.status})`);
      setAttachments(
        await api<AttachmentDto[]>(`/api/items/${itemId}/attachments`),
      );
    },
    [itemId],
  );

  const remove = useCallback(
    async (attachmentId: string) => {
      await api(`/api/items/${itemId}/attachments/${attachmentId}`, {
        method: "DELETE",
      });
      setAttachments((prev) =>
        prev.filter((a) => a.attachmentId !== attachmentId),
      );
    },
    [itemId],
  );

  const downloadUrl = useCallback(
    async (attachmentId: string) => {
      const r = await api<{ downloadUrl: string }>(
        `/api/items/${itemId}/attachments/${attachmentId}/download-url`,
      );
      return r.downloadUrl;
    },
    [itemId],
  );

  return { attachments, upload, remove, downloadUrl };
}
