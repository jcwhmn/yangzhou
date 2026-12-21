"use client";

/** YPJ-615(spec 0385 S3 §2.9):表格浮动控件——增删行列 / 移列 / 表头切换 / 删表。
 *  由光标所在的表格 DOM 定位(@floating-ui/dom),不依赖编辑器内部坐标。 */
import { useEffect, useRef, useState } from "react";
import { Box, Portal, ToggleButton, Tooltip } from "@mui/material";
import AddBoxIcon from "@mui/icons-material/AddBox";
import DeleteIcon from "@mui/icons-material/Delete";
import DeleteOutlineIcon from "@mui/icons-material/DeleteOutline";
import KeyboardArrowDownIcon from "@mui/icons-material/KeyboardArrowDown";
import KeyboardArrowLeftIcon from "@mui/icons-material/KeyboardArrowLeft";
import KeyboardArrowRightIcon from "@mui/icons-material/KeyboardArrowRight";
import KeyboardArrowUpIcon from "@mui/icons-material/KeyboardArrowUp";
import TableRowsIcon from "@mui/icons-material/TableRows";
import { computePosition, flip, offset, shift } from "@floating-ui/dom";
import type { Editor } from "@tiptap/react";
import { t } from "@/lib/texts";
import { moveColumn } from "@/lib/content/descriptionEditor";

type Props = {
  editor: Editor;
  tableEl: HTMLElement;
  /** 内容/选区每次变化 +1:内容重排后表格位置会变,浮条要重算 */
  revision: number;
};

function Btn({
  label,
  onClick,
  children,
}: {
  label: string;
  onClick: () => void;
  children: React.ReactNode;
}) {
  return (
    <Tooltip title={label}>
      <span>
        <ToggleButton
          size="small"
          value={label}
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

export default function TableControls({ editor, tableEl, revision }: Props) {
  const ref = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ top: number; left: number } | null>(null);

  useEffect(() => {
    let alive = true;
    const place = () => {
      if (!ref.current) return;
      void computePosition(tableEl, ref.current, {
        strategy: "fixed", // 浮层是 position:fixed,坐标必须同策略算,否则页面滚动后偏位
        placement: "top-start",
        middleware: [offset(4), flip(), shift({ padding: 4 })],
      })
        .then(({ x, y }) => {
          if (alive) setPos({ top: y, left: x });
        })
        .catch(() => {}); // 定位失败不影响编辑(浮条留在屏外)
    };
    place();
    // jsdom 无 ResizeObserver:单测里退化为一次性定位,真机滚动/resize 重算
    const ro =
      typeof ResizeObserver === "undefined" ? null : new ResizeObserver(place);
    ro?.observe(tableEl);
    window.addEventListener("scroll", place, true);
    window.addEventListener("resize", place);
    return () => {
      alive = false;
      ro?.disconnect();
      window.removeEventListener("scroll", place, true);
      window.removeEventListener("resize", place);
    };
  }, [tableEl, revision]);

  const run = (fn: () => void) => () => {
    fn();
  };
  const tbi = t.markdown.tableTool;

  return (
    <Portal>
      <Box
        ref={ref}
        role="toolbar"
        aria-label={t.markdown.tableToolbar}
        sx={{
          position: "fixed",
          top: pos?.top ?? -9999,
          left: pos?.left ?? -9999,
          display: "flex",
          gap: 0.25,
          p: 0.25,
          borderRadius: 1,
          bgcolor: "background.paper",
          boxShadow: 2,
          zIndex: 1500,
        }}
      >
        <Btn
          label={tbi.addRowBefore}
          onClick={run(() => editor.chain().focus().addRowBefore().run())}
        >
          <KeyboardArrowUpIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.addRowAfter}
          onClick={run(() => editor.chain().focus().addRowAfter().run())}
        >
          <TableRowsIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.addColBefore}
          onClick={run(() => editor.chain().focus().addColumnBefore().run())}
        >
          <KeyboardArrowLeftIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.addColAfter}
          onClick={run(() => editor.chain().focus().addColumnAfter().run())}
        >
          <KeyboardArrowRightIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.deleteRow}
          onClick={run(() => editor.chain().focus().deleteRow().run())}
        >
          <DeleteOutlineIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.deleteCol}
          onClick={run(() => editor.chain().focus().deleteColumn().run())}
        >
          <DeleteIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.moveColLeft}
          onClick={run(() => moveColumn(editor, -1))}
        >
          <KeyboardArrowLeftIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.moveColRight}
          onClick={run(() => moveColumn(editor, 1))}
        >
          <KeyboardArrowRightIcon fontSize="small" />
        </Btn>
        <Btn
          label={tbi.toggleHeader}
          onClick={run(() => editor.chain().focus().toggleHeaderRow().run())}
        >
          H
        </Btn>
        <Btn
          label={tbi.deleteTable}
          onClick={run(() => editor.chain().focus().deleteTable().run())}
        >
          ✕
        </Btn>
      </Box>
    </Portal>
  );
}
