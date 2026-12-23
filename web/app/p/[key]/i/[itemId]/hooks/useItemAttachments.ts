// YPJ-500 S1:附件域状态与动作(同 useItemComments 范式;presign PUT 直传,字节不经后端)
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import type { AttachmentDto, AttachmentUploaded } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

export function useItemAttachments(
  itemId: string,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的附件(未到传 PREFETCH_WAIT,undefined = 自己拉) */
  initial?: AttachmentDto[] | typeof PREFETCH_WAIT,
) {
  const [attachments, setAttachments] = useState<AttachmentDto[]>([]);

  // YPJ-567(spec 0332):首拉与重拉同一实现——评论发送后 page 组装层调 reload 刷附件区
  const reload = useCallback(async () => {
    if (!itemId) return;
    setAttachments(
      await api<AttachmentDto[]>(`/api/items/${itemId}/attachments`),
    );
  }, [itemId]);

  useEffect(() => {
    if (initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setAttachments(initial);
      return;
    }
    reload().catch(() => {});
  }, [reload, initial]);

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
      // YPJ-621(spec 0401 S2):回传注册结果(attachmentId 供 slash 图片/附件拼规范引用 URL);旧调用方忽略返回值不受影响
      return reg;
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

  return { attachments, upload, remove, downloadUrl, reload };
}
