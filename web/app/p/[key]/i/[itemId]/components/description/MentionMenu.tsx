"use client";
/** YPJ-619(spec 0400 §2.4):@ 候选面板(React 浮层),形态与 SlashMenu 同构。
 *  挂载时置 storage.panelMounted → 引擎才拦截按键;候选取项目成员池(不跨项目泄露目录)。
 *  拉取失败静默:面板仍挂但候选为空 → 过滤恒空,Enter/点击不动作,`@` 保持纯文本。 */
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

import { api } from "@/lib/api";
import {
  executeMention,
  getMentionPanelState,
  mentionStorage,
  type MentionCandidate,
} from "@/lib/content/mentionSuggest";
import { t } from "@/lib/texts";

export default function MentionMenu({
  editor,
  projectKey,
}: {
  editor: Editor;
  projectKey: string;
}) {
  const st = useEditorState({
    editor,
    // 首帧 editor 为 null(useEditor 异步创建):selector 不守卫会 null.state 整页崩(QA 实锤)
    selector: ({ editor: ed }) => (ed ? getMentionPanelState(ed) : null),
  });

  useEffect(() => {
    if (!editor) return;
    mentionStorage(editor).panelMounted = true;
    let alive = true;
    // 成员池一次拉取;MemberDto → 候选(禁用成员不过滤,渲染侧可见即可提及)
    api<{ memberId: string; displayName: string }[]>(
      `/api/projects/${projectKey}/members`,
    )
      .then((rows) => {
        if (alive)
          mentionStorage(editor).candidates = rows.map(
            (m): MentionCandidate => ({
              id: m.memberId,
              label: m.displayName,
            }),
          );
      })
      .catch(() => {});
    return () => {
      alive = false;
      mentionStorage(editor).panelMounted = false;
    };
  }, [editor, projectKey]);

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
      <Paper elevation={3} data-testid="mention-menu">
        <Box
          component={List}
          dense
          sx={{ minWidth: 180, py: 0.5 }}
          aria-label={t.markdown.mentionPanelLabel}
        >
          {st.items.length === 0 ? (
            <Box sx={{ px: 2, py: 1, color: "text.secondary" }}>
              {t.markdown.mentionEmpty}
            </Box>
          ) : (
            st.items.map((cand, i) => (
              <ListItemButton
                key={cand.id}
                data-testid={`mention-item-${cand.id}`}
                selected={i === st.activeIndex}
                // mousedown 不夺焦:编辑器失焦会先关面板,click 就丢了(646 同款)
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => executeMention(editor, cand, st.from)}
                sx={{ py: 0.25 }}
              >
                <ListItemText primary={cand.label} />
              </ListItemButton>
            ))
          )}
        </Box>
      </Paper>
    </Popper>
  );
}
