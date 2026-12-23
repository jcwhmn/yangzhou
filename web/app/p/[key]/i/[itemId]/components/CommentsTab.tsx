"use client";

import { useEffect, useRef, useState } from "react";
import { Box, Button, Chip, Stack, TextField, Typography } from "@mui/material";
import dynamic from "next/dynamic";

import { useConnection } from "@/lib/connection-store";
import { t } from "@/lib/texts";

// spec 0388(YPJ-616):Tiptap 编辑器不进首屏包体(与描述编辑器同策略)
const CommentEditor = dynamic(() => import("./comments/CommentEditor"), {
  ssr: false,
});

import { MarkdownBody } from "@/components/MarkdownBody";
import type { AttachmentDto, CommentDto } from "../types";
import type { DraftAttachment } from "../hooks/useItemComments";

/** 评论卡缩略图:挂载时取预签 GET URL 渲染,失败降级文件名;点击取新 URL 开原图(spec 0301 §2.2)。 */
function CommentThumb({
  attachment,
  onGetUrl,
}: {
  attachment: AttachmentDto;
  onGetUrl: (attachmentId: string) => Promise<string>;
}) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let alive = true;
    onGetUrl(attachment.attachmentId)
      .then((u) => {
        if (alive) setSrc(u);
      })
      .catch(() => {
        if (alive) setFailed(true);
      });
    return () => {
      alive = false;
    };
  }, [attachment.attachmentId, onGetUrl]);

  const open = () => {
    onGetUrl(attachment.attachmentId)
      .then((u) => window.open(u, "_blank"))
      .catch(() => {});
  };

  if (!src || failed) {
    return (
      <Box
        onClick={failed ? open : undefined}
        sx={{
          width: 64,
          height: 64,
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          border: "1px solid",
          borderColor: "divider",
          borderRadius: 1,
          p: 0.5,
          overflow: "hidden",
          cursor: failed ? "pointer" : "default",
        }}
      >
        <Typography variant="caption" noWrap>
          {failed ? attachment.filename : "…"}
        </Typography>
      </Box>
    );
  }

  return (
    <Box
      component="img"
      alt={attachment.filename}
      src={src}
      onClick={open}
      sx={{
        width: 64,
        height: 64,
        objectFit: "cover",
        borderRadius: 1,
        border: "1px solid",
        borderColor: "divider",
        cursor: "pointer",
      }}
    />
  );
}

/** CommentsTab(YPJ-251 自 page.tsx 搬出;评论数据 page 统一加载经 props 下发,动作回调上行;YPJ-500 加贴图草稿与附件缩略图) */
export function CommentsTab({
  projectKey,

  comments,

  attachments,

  newComment,

  drafts,

  onCommentChange,

  onAdd,

  onRemove,

  onPasteFiles,

  onRemoveDraft,

  onGetUrl,

  onEdit,

  pendingDraft,

  onRecoverDraft,

  onDiscardDraft,
}: {
  /** 项目 KEY(@ 候选拉成员池用,spec 0400) */
  projectKey: string;

  comments: CommentDto[];

  attachments: AttachmentDto[];

  newComment: string;

  drafts: DraftAttachment[];

  onCommentChange: (v: string) => void;

  onAdd: () => void | Promise<void>;

  onRemove: (commentId: string) => void;

  onPasteFiles: (files: FileList | File[] | null) => void;

  onRemoveDraft: (key: string) => void;

  onGetUrl: (attachmentId: string) => Promise<string>;

  /** 0399(YPJ-618):编辑评论正文(项目成员皆可;保存成功由调用方回填) */
  onEdit: (commentId: string, body: string) => Promise<void>;

  /** spec 0386(YPJ-633 S1):存在的未发送草稿(仅提示,恢复由用户点) */
  pendingDraft: string | null;

  onRecoverDraft: () => void;

  onDiscardDraft: () => void;
}) {
  const blockSend = drafts.some((d) => d.status !== "done");

  // spec 0386(YPJ-633 S3):离线(后端不可达)禁发,恢复后自动可用
  const offline = useConnection();

  // spec 0388(YPJ-616 S1):发送在飞时锁编辑器与按钮,避免提交后再改
  const [sending, setSending] = useState(false);
  const send = async () => {
    if (sending) return;
    setSending(true);
    try {
      await onAdd();
    } catch {
      // spec 0388 S3:发送失败(离线/服务端错)内容留在编辑器,不吞掉用户输入;错误不另设 UI
    } finally {
      setSending(false);
    }
  };
  // 0399(YPJ-618):单条评论内联编辑(失败原地报错,内容不丢)
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editBody, setEditBody] = useState("");
  const [editError, setEditError] = useState("");
  const [editSaving, setEditSaving] = useState(false);
  const startEdit = (c: CommentDto) => {
    setEditingId(c.commentId);
    setEditBody(c.body);
    setEditError("");
  };
  const cancelEdit = () => {
    setEditingId(null);
    setEditError("");
  };
  const saveEdit = async () => {
    if (!editingId || editSaving) return;
    setEditSaving(true);
    setEditError("");
    try {
      await onEdit(editingId, editBody.trim());
      setEditingId(null);
    } catch (e) {
      setEditError(e instanceof Error ? e.message : t.item.commentEditFailed);
    } finally {
      setEditSaving(false);
    }
  };

  // YPJ-514(spec 0322):点选本地文件按钮——0301 设计了隐式 input 但未接线,本票补上(粘贴链不动)
  const pickInput = useRef<HTMLInputElement>(null);

  return (
    <>
      <Typography variant="h6" sx={{ mb: 1 }}>
        评论
      </Typography>

      {offline && (
        <Typography variant="body2" color="warning.main" sx={{ mb: 1 }}>
          {t.item.offlineSaveBlocked}
        </Typography>
      )}

      {/* spec 0386:有草稿只提示不自动回填,避免覆盖用户当前输入 */}
      {pendingDraft !== null && (
        <Stack direction="row" spacing={1} alignItems="center" sx={{ mb: 1 }}>
          <Typography variant="body2" color="text.secondary">
            {t.item.draftPending}
          </Typography>
          <Button size="small" onClick={onRecoverDraft}>
            {t.item.draftRecover}
          </Button>
          <Button size="small" color="inherit" onClick={onDiscardDraft}>
            {t.item.draftDiscard}
          </Button>
        </Stack>
      )}

      {/* YPJ-532:输入区置顶(评论多时输入框首屏可见);发送后新评论入列 */}
      <Stack direction="row" spacing={1} sx={{ mb: 1 }}>
        <Box sx={{ flex: 1, minWidth: 0 }}>
          <CommentEditor
            projectKey={projectKey}
            value={newComment}
            onUpdate={onCommentChange}
            onSubmit={() => void send()}
            onPasteFiles={onPasteFiles}
            disabled={sending}
            placeholder={t.markdown.commentEditorLabel}
          />
        </Box>

        <Button
          variant="outlined"
          onClick={() => pickInput.current?.click()}
          aria-label={t.item.attachmentsPick}
        >
          📎
        </Button>
        <input
          ref={pickInput}
          type="file"
          multiple
          hidden
          onChange={(e) => {
            onPasteFiles(e.target.files);
            e.target.value = "";
          }}
        />
        <Button
          variant="outlined"
          onClick={() => void send()}
          disabled={!newComment.trim() || blockSend || offline || sending}
        >
          发送
        </Button>
      </Stack>

      {drafts.length > 0 && (
        <Stack direction="row" spacing={1} sx={{ mb: 1 }}>
          {drafts.map((d) => (
            <Chip
              key={d.key}
              size="small"
              color={d.status === "failed" ? "error" : "default"}
              label={`${d.filename} ${
                d.status === "uploading"
                  ? t.item.attachmentsDraftUploading
                  : d.status === "failed"
                    ? (d.error ?? t.item.attachmentsDraftFailed)
                    : ""
              }`}
              onDelete={() => onRemoveDraft(d.key)}
            />
          ))}
        </Stack>
      )}

      <Stack spacing={1} sx={{ mb: 0 }}>
        {comments.map((c) => (
          <Box
            key={c.commentId}
            sx={{
              p: 1.5,
              bgcolor: "background.paper",
              borderRadius: 1,
              border: "1px solid",
              borderColor: "divider",
            }}
          >
            <Stack
              direction="row"
              justifyContent="space-between"
              alignItems="center"
            >
              <Typography variant="caption" color="text.secondary">
                {c.author} · {new Date(c.createdAt).toLocaleString("zh-CN")}
                {c.edited && (
                  <Chip
                    size="small"
                    label={t.item.commentEdited}
                    data-testid="comment-edited"
                    sx={{ ml: 1, height: 18 }}
                  />
                )}
              </Typography>

              <Box>
                <Button
                  size="small"
                  data-testid={`comment-edit-${c.commentId}`}
                  disabled={editingId === c.commentId}
                  onClick={() => startEdit(c)}
                >
                  {t.item.commentEdit}
                </Button>
                <Button
                  size="small"
                  color="error"
                  onClick={() => onRemove(c.commentId)}
                >
                  删除
                </Button>
              </Box>
            </Stack>

            {editingId === c.commentId ? (
              <Box sx={{ mt: 1 }}>
                <TextField
                  value={editBody}
                  onChange={(e) => setEditBody(e.target.value)}
                  multiline
                  minRows={3}
                  fullWidth
                  disabled={editSaving}
                  inputProps={{ "aria-label": t.item.commentEditLabel }}
                  data-testid="comment-edit-input"
                />
                {editError && (
                  <Typography variant="body2" color="error" sx={{ mt: 1 }}>
                    {editError}
                  </Typography>
                )}
                <Stack direction="row" spacing={1} sx={{ mt: 1 }}>
                  <Button
                    size="small"
                    variant="contained"
                    data-testid="comment-edit-save"
                    disabled={!editBody.trim() || editSaving || offline}
                    onClick={() => void saveEdit()}
                  >
                    {t.item.save}
                  </Button>
                  <Button
                    size="small"
                    data-testid="comment-edit-cancel"
                    disabled={editSaving}
                    onClick={cancelEdit}
                  >
                    {t.markdown.cancel}
                  </Button>
                </Stack>
              </Box>
            ) : (
              /* YPJ-613(spec 0378):评论展示统一 Markdown 只读渲染,切段三型不回退 */
              <MarkdownBody
                text={c.body}
                onGetUrl={onGetUrl}
                attachments={attachments}
              />
            )}

            {c.attachments.length > 0 && (
              <Stack direction="row" spacing={1} sx={{ mt: 1 }}>
                {c.attachments.map((a) => (
                  <CommentThumb
                    key={a.attachmentId}
                    attachment={a}
                    onGetUrl={onGetUrl}
                  />
                ))}
              </Stack>
            )}
          </Box>
        ))}
      </Stack>
    </>
  );
}
