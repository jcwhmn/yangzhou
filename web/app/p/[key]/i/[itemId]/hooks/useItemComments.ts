// YPJ-257 页面重构(纯结构):评论域状态与动作自 page 下沉;YPJ-500(spec 0301)加评论贴图草稿链
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";

import { t } from "@/lib/texts";

import type { AttachmentUploaded, CommentDto } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

export type DraftAttachment = {
  key: string;
  attachmentId?: string;
  filename: string;
  status: "uploading" | "done" | "failed";
  /** YPJ-563(spec 0327):失败原因(后端 message / 空文件预拦),chip 直接显示 */
  error?: string;
};

export function useItemComments(
  itemId: string,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的评论(未到传 PREFETCH_WAIT,undefined = 自己拉) */
  initial?: CommentDto[] | typeof PREFETCH_WAIT,
) {
  const [comments, setComments] = useState<CommentDto[]>([]);

  const [newComment, setNewComment] = useState("");

  const [drafts, setDrafts] = useState<DraftAttachment[]>([]);

  useEffect(() => {
    if (!itemId || initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setComments(initial);
      return;
    }
    api<CommentDto[]>(`/api/items/${itemId}/comments`)
      .then(setComments)
      .catch(() => {});
  }, [itemId, initial]);

  const addComment = useCallback(async () => {
    if (!newComment.trim()) return;
    // spec 0301 真值表:有上传中/失败草稿禁发
    if (drafts.some((d) => d.status !== "done")) return;

    await api(`/api/items/${itemId}/comments`, {
      method: "POST",
      body: JSON.stringify({
        body: newComment.trim(),
        attachmentIds: drafts.flatMap((d) =>
          d.attachmentId ? [d.attachmentId] : [],
        ),
      }),
    });

    setNewComment("");

    setDrafts([]);

    setComments(await api<CommentDto[]>(`/api/items/${itemId}/comments`));
  }, [itemId, newComment, drafts]);

  const removeComment = useCallback(async (commentId: string) => {
    await api(`/api/comments/${commentId}`, { method: "DELETE" });

    setComments((prev) => prev.filter((c) => c.commentId !== commentId));
  }, []);

  /** 粘贴/选择的图片即时上传为草稿附件(register→presign PUT→done/failed)。 */
  const uploadDrafts = useCallback(
    async (files: FileList | File[] | null) => {
      if (!files) return;
      for (const file of Array.from(files)) {
        const key = `${Date.now()}-${Math.random()}`;
        // YPJ-563(spec 0327):0 字节不发请求,前置拦截
        if (file.size === 0) {
          setDrafts((prev) => [
            ...prev,
            {
              key,
              filename: file.name,
              status: "failed",
              error: t.item.attachmentEmptyFile,
            },
          ]);
          continue;
        }
        setDrafts((prev) => [
          ...prev,
          { key, filename: file.name, status: "uploading" },
        ]);
        try {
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
          setDrafts((prev) =>
            prev.map((d) =>
              d.key === key
                ? { ...d, attachmentId: reg.attachmentId, status: "done" }
                : d,
            ),
          );
        } catch (e) {
          // YPJ-563(spec 0327):透出后端 message(api() 抛 ApiError(message))
          setDrafts((prev) =>
            prev.map((d) =>
              d.key === key
                ? {
                    ...d,
                    status: "failed",
                    error: e instanceof Error ? e.message : String(e),
                  }
                : d,
            ),
          );
        }
      }
    },
    [itemId],
  );

  const removeDraft = useCallback((key: string) => {
    setDrafts((prev) => prev.filter((d) => d.key !== key));
  }, []);

  return {
    comments,
    newComment,
    setNewComment,
    addComment,
    removeComment,
    drafts,
    uploadDrafts,
    removeDraft,
  };
}
