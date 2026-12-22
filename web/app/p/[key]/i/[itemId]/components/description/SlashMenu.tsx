"use client";
/** YPJ-645(spec 0391):Slash 命令面板(React 浮层)。
 *  引擎状态读 getSlashPanelState;挂载时置 storage.panelMounted → 引擎才开始拦截按键
 *  (评论编辑器复用 descriptionExtensions 但不挂本组件 → `/` 纯文本直出,§3.4)。 */
import {
  Box,
  List,
  ListItemButton,
  ListItemText,
  Paper,
  Popper,
} from "@mui/material";
import { useEditorState, type Editor } from "@tiptap/react";
import { useEffect } from "react";
import {
  builtinCommands,
  executeSlash,
  getSlashPanelState,
  slashStorage,
} from "@/lib/content/slashCommands";
import { templateToCommand } from "@/lib/content/descriptionEditor";
import { listContentTemplates } from "@/lib/api";
import { t } from "@/lib/texts";

export default function SlashMenu({ editor }: { editor: Editor }) {
  const st = useEditorState({
    editor,
    selector: ({ editor: ed }) => getSlashPanelState(ed),
  });

  useEffect(() => {
    slashStorage(editor).panelMounted = true;
    // YPJ-648(spec 0394):模板命令组拉取一次;失败静默降级为仅内置(0391 §3.4 纪律)
    let alive = true;
    listContentTemplates()
      .then((tpls) => {
        if (alive)
          slashStorage(editor).commands = [
            ...builtinCommands,
            ...tpls.filter((tpl) => tpl.enabled).map(templateToCommand),
          ];
      })
      .catch(() => {});
    return () => {
      alive = false;
      slashStorage(editor).panelMounted = false;
    };
  }, [editor]);

  if (!st) return null;
  const anchor = {
    node: document.body,
    getBoundingClientRect: () =>
      new DOMRect(st.left, st.bottom ?? st.top, 0, 0),
  };
  return (
    <Popper
      open
      placement="bottom-start"
      anchorEl={anchor}
      sx={{ zIndex: 1300 }}
    >
      <Paper elevation={3} data-testid="slash-menu">
        <Box
          component={List}
          dense
          sx={{ minWidth: 180, py: 0.5 }}
          aria-label={t.markdown.slashPanelLabel}
        >
          {st.items.length === 0 ? (
            <Box sx={{ px: 2, py: 1, color: "text.secondary" }}>
              {t.markdown.slashEmpty}
            </Box>
          ) : (
            st.items.map((cmd, i) => (
              <ListItemButton
                key={cmd.id}
                data-testid={`slash-item-${cmd.id}`}
                selected={i === st.activeIndex}
                // 阻止 mousedown 抢焦点:编辑器 blur 会关面板(spec 0391 §3.1)→ 条目在 mouseup 前被移除,点按永远点不中
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => executeSlash(editor, cmd, st.from)}
                sx={{ py: 0.25 }}
              >
                <ListItemText primary={cmd.label} />
              </ListItemButton>
            ))
          )}
        </Box>
      </Paper>
    </Popper>
  );
}
