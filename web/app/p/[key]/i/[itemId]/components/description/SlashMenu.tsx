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
  executeSlash,
  getSlashPanelState,
  slashStorage,
} from "@/lib/content/slashCommands";
import { t } from "@/lib/texts";

export default function SlashMenu({ editor }: { editor: Editor }) {
  const st = useEditorState({
    editor,
    selector: ({ editor: ed }) => getSlashPanelState(ed),
  });

  useEffect(() => {
    slashStorage(editor).panelMounted = true;
    return () => {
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
                // mousedown 不夺焦:编辑器失焦会先关面板,click 就丢了(646 QA 实锤)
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
