"use client";
// spec 0278(YPJ-389):详情右栏「关联」段——票间通用关系 relates_to,与父子/依赖正交
// (不进 blocked/甘特/可行性)。编号直达录入复用子条目的 parseNumberInput/matchNumber 纯函数;
// 软删邻居由后端列表过滤(前端无需再滤);物理删级联在库层。
import { useCallback, useEffect, useState } from "react";
import {
  Box,
  Button,
  IconButton,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import CloseIcon from "@mui/icons-material/Close";
import { api } from "@/lib/api";
import { t } from "@/lib/texts";
import { tokens } from "@/lib/tokens";
import {
  matchNumber,
  numberPrefix,
  parseNumberInput,
} from "@/lib/subitemNumber";

type RelationRow = {
  relationItemId: string;
  itemId: string;
  number: string;
  title: string;
  kind: string;
};

export function RelationsSection({
  projectKey,
  itemId,
}: {
  projectKey: string;
  itemId: string;
}) {
  const [rows, setRows] = useState<RelationRow[]>([]);
  const [items, setItems] = useState<
    { itemId: string; number: string; title: string }[]
  >([]);
  const [input, setInput] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    if (!itemId) return;
    try {
      const [rs, list] = await Promise.all([
        api<{ relations: RelationRow[] }>(`/api/items/${itemId}/relations`),
        api<{ itemId: string; number: string; title: string }[]>(
          `/api/projects/${projectKey}/items`,
        ),
      ]);
      setRows(rs.relations);
      setItems(list);
    } catch {
      // 同依赖区:右栏辅助信息,加载失败静默(动作失败行内报错)
    }
  }, [itemId, projectKey]);

  useEffect(() => {
    load();
  }, [load]);

  async function add() {
    const parsed = parseNumberInput(input, numberPrefix(projectKey));
    if (parsed.state === "empty") return;
    if (parsed.state === "invalid") {
      setError(t.sidebar.relationsInvalid);
      return;
    }
    const hit = matchNumber(items, parsed.number);
    if (!hit) {
      setError(t.sidebar.relationsNotFound(parsed.number));
      return;
    }
    if (hit.itemId === itemId) {
      setError(t.sidebar.relationsSelf);
      return;
    }
    setBusy(true);
    setError("");
    try {
      await api(`/api/items/${itemId}/relations`, {
        method: "POST",
        body: JSON.stringify({ relatedItemId: hit.itemId }),
      });
      setInput("");
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : t.sidebar.relationsFailed);
    } finally {
      setBusy(false);
    }
  }

  async function remove(rowId: string) {
    setError("");
    try {
      await api(`/api/relations/${rowId}`, { method: "DELETE" });
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : t.sidebar.relationsFailed);
    }
  }

  return (
    <Box sx={{ mt: 2 }}>
      <Typography variant="caption" color="text.secondary">
        {t.sidebar.relations}
      </Typography>
      <Stack spacing={0.5} sx={{ mt: 0.5 }}>
        {rows.map((r) => (
          <Stack
            key={r.relationItemId}
            direction="row"
            alignItems="center"
            spacing={0.5}
          >
            <Box sx={{ flex: 1, minWidth: 0, fontSize: tokens.font.md }}>
              {r.number} {r.title}
            </Box>
            <IconButton
              size="small"
              aria-label={`${t.sidebar.relationsRemove} ${r.number}`}
              onClick={() => remove(r.relationItemId)}
            >
              <CloseIcon fontSize="small" />
            </IconButton>
          </Stack>
        ))}
        <Stack direction="row" spacing={1} alignItems="center">
          <TextField
            size="small"
            label={t.sidebar.relations}
            placeholder={t.sidebar.relationsPlaceholder}
            value={input}
            onChange={(e) => {
              setInput(e.target.value);
              if (error) setError("");
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !busy) add();
            }}
            fullWidth
            error={error !== ""}
            helperText={error}
            disabled={busy}
          />
          <Button
            size="small"
            variant="outlined"
            disabled={busy || !input}
            onClick={add}
          >
            {t.sidebar.relationsAdd}
          </Button>
        </Stack>
      </Stack>
    </Box>
  );
}
