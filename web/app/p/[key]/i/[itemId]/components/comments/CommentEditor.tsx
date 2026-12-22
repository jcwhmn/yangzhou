"use client";

/**
 * YPJ-616(spec 0388 S1):评论混合编辑器(紧凑模式)。
 * 复用 615 的扩展集与 Markdown 序列化;只做评论需要的高频工具栏。
 * 只被 next/dynamic({ssr:false}) 载入 —— Tiptap 不进详情页首屏包体。
 */
import { useEffect, useRef } from "react";
import { Box, Tooltip, ToggleButton } from "@mui/material";
import FormatBoldIcon from "@mui/icons-material/FormatBold";
import FormatItalicIcon from "@mui/icons-material/FormatItalic";
import StrikethroughSIcon from "@mui/icons-material/StrikethroughS";
import CodeIcon from "@mui/icons-material/Code";
import FormatListBulletedIcon from "@mui/icons-material/FormatListBulleted";
import FormatListNumberedIcon from "@mui/icons-material/FormatListNumbered";
import LinkIcon from "@mui/icons-material/Link";
import { EditorContent, useEditor, useEditorState } from "@tiptap/react";

import {
  descriptionExtensions,
  loadMarkdown,
} from "@/lib/content/descriptionEditor";
import { getMentionPanelState } from "@/lib/content/mentionSuggest";
import MentionMenu from "../description/MentionMenu";
import { t } from "@/lib/texts";

type Props = {
  /** 项目 KEY(@ 候选拉成员池用,spec 0400) */
  projectKey: string;
  /** 初始 Markdown(只在挂载时读一次;之后由本组件 onUpdate 回传) */
  value: string;
  onUpdate: (md: string) => void;
  /** Enter 发送(Shift+Enter 换行;IME 选词回车不发送) */
  onSubmit: () => void;
  /** 发送中:禁用输入(避免改已提交内容) */
  disabled?: boolean;
  placeholder?: string;
  /** 粘贴文件/图片 → 既有附件上传链(spec 0301;S1 里只保证不回归) */
  onPasteFiles?: (files: FileList | File[]) => void;
};

function TB({
  label,
  active,
  onClick,
  children,
}: {
  label: string;
  active?: boolean;
  onClick: () => void;
  children: React.ReactNode;
}) {
  return (
    <Tooltip title={label}>
      <span>
        <ToggleButton
          size="small"
          value={label}
          selected={!!active}
          aria-label={label}
          onClick={onClick}
          sx={{ p: 0.25, border: 0 }}
        >
          {children}
        </ToggleButton>
      </span>
    </Tooltip>
  );
}

export default function CommentEditor({
  projectKey,
  value,
  onUpdate,
  onSubmit,
  disabled,
  placeholder,
  onPasteFiles,
}: Props) {
  // 回调走 ref:编辑器实例只建一次,避免闭包捕获首帧的 onSubmit
  const submitRef = useRef(onSubmit);
  submitRef.current = onSubmit;
  // spec 0388 S3:记下自己回传过的那一串,区分「外部改 value」与「自己 onUpdate」
  const lastEmitted = useRef<string | null>(null);

  const editor = useEditor({
    extensions: descriptionExtensions,
    content: "",
    onCreate: ({ editor }) => {
      lastEmitted.current = value;
      loadMarkdown(editor, value);
    },
    onUpdate: ({ editor }) => {
      const md = editor.getMarkdown();
      lastEmitted.current = md;
      onUpdate(md);
    },
    editorProps: {
      attributes: {
        class: "yz-comment-editor",
        role: "textbox",
        "aria-multiline": "true",
        "aria-label": placeholder ?? t.markdown.commentEditorLabel,
        "data-placeholder": placeholder ?? t.markdown.commentEditorLabel,
        // spec 0388 S2:e2e 定位锚(textarea → contenteditable 后 getByPlaceholder 不再命中)
        "data-testid": "comment-editor",
      },
      handlePaste: (_view, event) => {
        const files = event.clipboardData?.files;
        if (files && files.length > 0 && onPasteFiles) {
          event.preventDefault();
          onPasteFiles(files);
          return true;
        }
        return false;
      },
      handleKeyDown: (view, event) => {
        if (event.key !== "Enter" || event.shiftKey) return false;
        // @ 面板激活时 Enter 归引擎(选中候选),不发送(spec 0400 §2.4)
        if (editor && getMentionPanelState(editor)) return false;
        // 中文输入法选词回车:isComposing(部分 IME 走 keyCode 229)不发送
        if (event.isComposing || event.keyCode === 229) return false;
        if (!view.state.doc.textContent.trim()) return false;
        event.preventDefault();
        submitRef.current();
        return true;
      },
    },
  });

  useEffect(() => {
    if (editor) editor.setEditable(!disabled);
  }, [editor, disabled]);

  // spec 0388 S3:外部 value 变更(发送成功清空、0386 恢复草稿)回灌编辑器;
  // 自己 onUpdate 的那串不回灌,否则打字时会被旧 prop 重置光标
  useEffect(() => {
    if (!editor || value === lastEmitted.current) return;
    lastEmitted.current = value;
    loadMarkdown(editor, value);
  }, [editor, value]);

  const s = useEditorState({
    editor,
    selector: ({ editor }) => ({
      bold: !!editor?.isActive("bold"),
      italic: !!editor?.isActive("italic"),
      strike: !!editor?.isActive("strike"),
      code: !!editor?.isActive("code"),
      bulletList: !!editor?.isActive("bulletList"),
      orderedList: !!editor?.isActive("orderedList"),
      link: !!editor?.isActive("link"),
    }),
  });

  const setLink = () => {
    if (!editor) return;
    const href = window.prompt(t.markdown.linkPrompt, "https://");
    if (href === null) return;
    if (!/^https?:\/\//i.test(href)) {
      window.alert(t.markdown.linkInvalid);
      return;
    }
    if (!href) {
      editor.chain().focus().extendMarkRange("link").unsetLink().run();
      return;
    }
    editor.chain().focus().extendMarkRange("link").setLink({ href }).run();
  };

  return (
    <Box
      sx={{
        border: 1,
        borderColor: "divider",
        borderRadius: 1,
        "& .ProseMirror": {
          minHeight: 72,
          maxHeight: 220,
          overflowY: "auto",
          p: 1,
          outline: "none",
        },
      }}
    >
      <Box
        role="toolbar"
        aria-label={t.markdown.commentToolbar}
        sx={{
          display: "flex",
          flexWrap: "wrap",
          alignItems: "center",
          gap: 0.25,
          p: 0.25,
          borderBottom: 1,
          borderColor: "divider",
        }}
      >
        <TB
          label={t.markdown.tool.bold}
          active={s?.bold}
          onClick={() => editor?.chain().focus().toggleBold().run()}
        >
          <FormatBoldIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.italic}
          active={s?.italic}
          onClick={() => editor?.chain().focus().toggleItalic().run()}
        >
          <FormatItalicIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.strike}
          active={s?.strike}
          onClick={() => editor?.chain().focus().toggleStrike().run()}
        >
          <StrikethroughSIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.code}
          active={s?.code}
          onClick={() => editor?.chain().focus().toggleCode().run()}
        >
          <CodeIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.bulletList}
          active={s?.bulletList}
          onClick={() => editor?.chain().focus().toggleBulletList().run()}
        >
          <FormatListBulletedIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.orderedList}
          active={s?.orderedList}
          onClick={() => editor?.chain().focus().toggleOrderedList().run()}
        >
          <FormatListNumberedIcon fontSize="small" />
        </TB>
        <TB label={t.markdown.tool.link} active={s?.link} onClick={setLink}>
          <LinkIcon fontSize="small" />
        </TB>
      </Box>
      <EditorContent editor={editor} />
      <MentionMenu editor={editor} projectKey={projectKey} />
    </Box>
  );
}
