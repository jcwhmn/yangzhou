"use client";

/** YPJ-615(spec 0385 S1):描述 Markdown 混合编辑器(Tiptap 3.35.3)。
 *  只被 next/dynamic({ssr:false}) 载入 —— 编辑器包(gzip ~166KB)不得进详情页首屏。 */
import { useEffect, useState, type ReactNode } from "react";
import { Box, Button, ToggleButton, Tooltip } from "@mui/material";
import ChecklistIcon from "@mui/icons-material/Checklist";
import CodeIcon from "@mui/icons-material/Code";
import DataObjectIcon from "@mui/icons-material/DataObject";
import FormatBoldIcon from "@mui/icons-material/FormatBold";
import FormatItalicIcon from "@mui/icons-material/FormatItalic";
import FormatListBulletedIcon from "@mui/icons-material/FormatListBulleted";
import FormatListNumberedIcon from "@mui/icons-material/FormatListNumbered";
import FormatQuoteIcon from "@mui/icons-material/FormatQuote";
import HorizontalRuleIcon from "@mui/icons-material/HorizontalRule";
import LinkIcon from "@mui/icons-material/Link";
import RedoIcon from "@mui/icons-material/Redo";
import StrikethroughSIcon from "@mui/icons-material/StrikethroughS";
import TableChartIcon from "@mui/icons-material/TableChart";
import UndoIcon from "@mui/icons-material/Undo";
import { EditorContent, useEditor, useEditorState } from "@tiptap/react";
import { t } from "@/lib/texts";
import {
  descriptionExtensions,
  findTableElement,
  loadMarkdown,
} from "@/lib/content/descriptionEditor";
import TableControls from "./TableControls";
import SlashMenu from "./SlashMenu";
import MentionMenu from "./MentionMenu";
import { slashStorage, type SlashUpload } from "@/lib/content/slashCommands";

type Props = {
  /** 项目 KEY(@ 候选拉成员池用,spec 0400) */
  projectKey: string;
  /** 初始 Markdown(只在挂载时读一次;编辑中值由本组件 onUpdate 回传页面) */
  value: string;
  onUpdate: (md: string) => void;
  onCancel: () => void;
  onSave: () => void;
  /** 粘贴文件/图片 → 既有附件上传链路(SRS §6.5,S2) */
  onPasteFiles?: (files: FileList) => void;
  /** YPJ-621(spec 0401 S2):slash /图片 /附件 的上传回调(页面组装:上传 → 附件标识);缺省 = 命令不进面板 */
  onSlashUpload?: SlashUpload;
};

const SAFE_HREF = /^https?:\/\//i;

/** 工具栏按钮(aria-pressed 由 ToggleButton 的 selected 给出,不重复写) */
function TB({
  label,
  active,
  disabled,
  onClick,
  children,
}: {
  label: string;
  active?: boolean;
  disabled?: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <Tooltip title={label}>
      {/* 禁用态 button 不冒泡事件 → Tooltip 需 span 包一层(MUI 提示) */}
      <span>
        <ToggleButton
          size="small"
          value={label}
          selected={!!active}
          disabled={disabled}
          aria-label={label}
          onClick={onClick}
          sx={{ p: 0.5, border: 0 }}
        >
          {children}
        </ToggleButton>
      </span>
    </Tooltip>
  );
}

export default function DescriptionEditor({
  projectKey,
  value,
  onUpdate,
  onCancel,
  onSave,
  onPasteFiles,
  onSlashUpload,
}: Props) {
  const editor = useEditor({
    extensions: descriptionExtensions,
    content: "",
    onCreate: ({ editor }) => loadMarkdown(editor, value),
    onUpdate: ({ editor }) => onUpdate(editor.getMarkdown()),
    editorProps: {
      attributes: {
        class: "yz-desc-editor",
        "aria-label": t.markdown.editorLabel,
      },
      // SRS §6.5:标题封顶 h3;裸 img 剥除(粘贴网页图不属于附件链路,外部 src 会被内容校验拒收)——其余 style/class/id/on*/iframe/meta 由 schema 天然剥离
      transformPastedHTML: (html) =>
        html.replace(/<img\b[^>]*>/gi, "").replace(/<(\/?)h[4-6]\b/gi, "<$1h3"),
      handlePaste: (_view, event) => {
        const files = event.clipboardData?.files;
        if (files && files.length > 0 && onPasteFiles) {
          event.preventDefault();
          onPasteFiles(files);
          return true;
        }
        return false;
      },
      handleKeyDown: (_view, event) => {
        // SRS §6.3:Ctrl/Cmd+Enter 保存描述
        if ((event.ctrlKey || event.metaKey) && event.key === "Enter") {
          onSave();
          return true;
        }
        return false;
      },
    },
  });

  // YPJ-621(spec 0401 S2):上传回调注入 slash storage(panelMounted 同款模式;卸载置空)
  useEffect(() => {
    if (!editor) return;
    slashStorage(editor).upload = onSlashUpload ?? null;
    return () => {
      slashStorage(editor).upload = null;
    };
  }, [editor, onSlashUpload]);

  const s = useEditorState({
    editor,
    selector: ({ editor }) => ({
      bold: !!editor?.isActive("bold"),
      italic: !!editor?.isActive("italic"),
      strike: !!editor?.isActive("strike"),
      code: !!editor?.isActive("code"),
      h1: !!editor?.isActive("heading", { level: 1 }),
      h2: !!editor?.isActive("heading", { level: 2 }),
      h3: !!editor?.isActive("heading", { level: 3 }),
      bulletList: !!editor?.isActive("bulletList"),
      orderedList: !!editor?.isActive("orderedList"),
      taskList: !!editor?.isActive("taskList"),
      link: !!editor?.isActive("link"),
      quote: !!editor?.isActive("blockquote"),
      codeBlock: !!editor?.isActive("codeBlock"),
      canUndo: !!editor?.can().undo(),
      canRedo: !!editor?.can().redo(),
    }),
  });

  // §2.9:光标在表格内 → 定位浮动控件;光移出/表格删除即收起
  const [tableEl, setTableEl] = useState<HTMLElement | null>(null);
  const [tableRev, setTableRev] = useState(0);
  useEffect(() => {
    if (!editor) return;
    const sync = () => {
      setTableEl(findTableElement(editor));
      setTableRev((v) => v + 1);
    };
    editor.on("selectionUpdate", sync);
    editor.on("update", sync);
    sync();
    return () => {
      editor.off("selectionUpdate", sync);
      editor.off("update", sync);
    };
  }, [editor]);

  if (!editor) return <Box sx={{ height: 240 }} />;

  function askLink() {
    if (!editor) return;
    const href = window.prompt(
      t.markdown.linkPrompt,
      String(editor.getAttributes("link").href ?? ""),
    );
    if (!href) return;
    if (!SAFE_HREF.test(href)) {
      window.alert(t.markdown.linkInvalid);
      return;
    }
    if (editor.state.selection.empty) {
      // 无选区:插入 URL 文本本身并挂链接(SRS §7.3 占位口径)
      editor
        .chain()
        .focus()
        .insertContent({
          type: "text",
          text: href,
          marks: [{ type: "link", attrs: { href } }],
        })
        .run();
      return;
    }
    editor.chain().focus().extendMarkRange("link").setLink({ href }).run();
  }

  return (
    <Box sx={{ border: 1, borderColor: "divider", borderRadius: 1 }}>
      <Box
        role="toolbar"
        aria-label={t.markdown.toolbar}
        sx={{
          display: "flex",
          flexWrap: "wrap",
          alignItems: "center",
          gap: 0.25,
          p: 0.5,
          borderBottom: 1,
          borderColor: "divider",
        }}
      >
        <TB
          label={t.markdown.tool.bold}
          active={s.bold}
          onClick={() => editor.chain().focus().toggleBold().run()}
        >
          <FormatBoldIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.italic}
          active={s.italic}
          onClick={() => editor.chain().focus().toggleItalic().run()}
        >
          <FormatItalicIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.strike}
          active={s.strike}
          onClick={() => editor.chain().focus().toggleStrike().run()}
        >
          <StrikethroughSIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.code}
          active={s.code}
          onClick={() => editor.chain().focus().toggleCode().run()}
        >
          <CodeIcon fontSize="small" />
        </TB>
        {[1, 2, 3].map((level) => (
          <TB
            key={level}
            label={t.markdown.tool[`h${level}` as "h1" | "h2" | "h3"]}
            active={s[`h${level}` as "h1" | "h2" | "h3"]}
            onClick={() =>
              editor
                .chain()
                .focus()
                .toggleHeading({ level: level as 1 | 2 | 3 })
                .run()
            }
          >
            {level === 1 ? "H1" : level === 2 ? "H2" : "H3"}
          </TB>
        ))}
        <TB
          label={t.markdown.tool.bulletList}
          active={s.bulletList}
          onClick={() => editor.chain().focus().toggleBulletList().run()}
        >
          <FormatListBulletedIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.orderedList}
          active={s.orderedList}
          onClick={() => editor.chain().focus().toggleOrderedList().run()}
        >
          <FormatListNumberedIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.taskList}
          active={s.taskList}
          onClick={() => editor.chain().focus().toggleTaskList().run()}
        >
          <ChecklistIcon fontSize="small" />
        </TB>
        <TB label={t.markdown.tool.link} active={s.link} onClick={askLink}>
          <LinkIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.quote}
          active={s.quote}
          onClick={() => editor.chain().focus().toggleBlockquote().run()}
        >
          <FormatQuoteIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.codeBlock}
          active={s.codeBlock}
          onClick={() => editor.chain().focus().toggleCodeBlock().run()}
        >
          <DataObjectIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.table}
          onClick={() =>
            editor
              .chain()
              .focus()
              .insertTable({ rows: 3, cols: 3, withHeaderRow: true })
              .run()
          }
        >
          <TableChartIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.divider}
          onClick={() => editor.chain().focus().setHorizontalRule().run()}
        >
          <HorizontalRuleIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.undo}
          disabled={!s.canUndo}
          onClick={() => editor.chain().focus().undo().run()}
        >
          <UndoIcon fontSize="small" />
        </TB>
        <TB
          label={t.markdown.tool.redo}
          disabled={!s.canRedo}
          onClick={() => editor.chain().focus().redo().run()}
        >
          <RedoIcon fontSize="small" />
        </TB>
        <Box sx={{ flexGrow: 1 }} />
        <Button size="small" onClick={onCancel} sx={{ textTransform: "none" }}>
          {t.markdown.cancel}
        </Button>
      </Box>

      <Box
        sx={{
          "& .yz-desc-editor": {
            minHeight: 200,
            maxHeight: 480,
            overflowY: "auto",
            p: 1.5,
            outline: "none",
            "& p": { my: 0.5 },
            "& h1, & h2, & h3": { mt: 1.5, mb: 0.5 },
            "& ul, & ol": { pl: 3, my: 0.5 },
            // 任务列表:Tiptap 输出 li > label(勾选) + div > p,压掉项目符号并让复选框与文本同排
            "& ul[data-type='taskList']": {
              listStyle: "none",
              pl: 0,
              "& li": { display: "flex", alignItems: "flex-start", gap: 0.5 },
              "& li > div": { flex: 1 },
              "& li > div > p": { my: 0 },
            },
            "& blockquote": {
              borderLeft: 3,
              borderColor: "divider",
              pl: 1.5,
              my: 0.5,
              color: "text.secondary",
            },
            "& pre": {
              bgcolor: "action.hover",
              p: 1.5,
              borderRadius: 1,
              overflowX: "auto",
            },
            "& code": { bgcolor: "action.hover", px: 0.5, borderRadius: 0.5 },
            "& pre code": { bgcolor: "transparent", p: 0 },
            "& .tableWrapper": { overflowX: "auto" },
            "& table": {
              borderCollapse: "collapse",
              my: 1,
              width: "100%",
              tableLayout: "auto",
            },
            "& th, & td": {
              border: 1,
              borderColor: "divider",
              p: 0.5,
              verticalAlign: "top",
              minWidth: 80,
            },
            "& th": { bgcolor: "action.hover" },
            "& hr": { border: 0, borderTop: 1, borderColor: "divider", my: 1 },
          },
        }}
      >
        <EditorContent editor={editor} />
        <SlashMenu editor={editor} />
        <MentionMenu editor={editor} projectKey={projectKey} />
      </Box>

      {tableEl && (
        <TableControls editor={editor} tableEl={tableEl} revision={tableRev} />
      )}
    </Box>
  );
}
