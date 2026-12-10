"use client";

import { Autocomplete, Button, Stack, TextField } from "@mui/material";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import {
  matchNumber,
  numberPrefix,
  parseNumberInput,
} from "@/lib/subitemNumber";
import { t } from "@/lib/texts";

type PickItem = { itemId: string; number: string; title: string };

/** 依赖录入(spec 0280/YPJ-425):原生 select → Autocomplete 模糊过滤 + 编号直达(回车即加)。
 *  编号解析/命中复用子条目的纯函数(同 RelationsSection)。 */
export function DependencyAddForm({
  projectKey,

  selfId,

  onAdd,
}: {
  projectKey: string;

  selfId: string;

  onAdd: (itemId: string) => void;
}) {
  const [items, setItems] = useState<PickItem[]>([]);

  const [input, setInput] = useState("");

  const [selected, setSelected] = useState<PickItem | null>(null);

  const [error, setError] = useState("");

  useEffect(() => {
    api<PickItem[]>(`/api/projects/${projectKey}/items`)
      .then((list) => setItems(list))

      .catch(() => setItems([]));
  }, [projectKey, selfId]);

  // 命中判定用未过滤列表(才区分得出"指向自身");选项列表才过滤自身
  const parsed = parseNumberInput(input, numberPrefix(projectKey));

  const hit = parsed.state === "ok" ? matchNumber(items, parsed.number) : null;

  const hitText =
    !error && hit && hit.itemId !== selfId
      ? t.item.dependencyHit(`${hit.number} ${hit.title}`)
      : "";

  /** 回车:已选中下拉项 → 直接加;否则按编号直达(命中/未命中/非法/自身各自提示) */
  function submit() {
    if (selected) {
      onAdd(selected.itemId);
      return;
    }

    if (parsed.state === "empty") return;

    if (parsed.state === "invalid") {
      setError(t.item.dependencyInvalid);
      return;
    }

    if (!hit) {
      setError(t.item.dependencyNotFound(parsed.number));
      return;
    }

    if (hit.itemId === selfId) {
      setError(t.item.dependencySelf);
      return;
    }

    setError("");
    onAdd(hit.itemId);
  }

  return (
    <Stack direction="row" spacing={1} alignItems="flex-start" sx={{ mb: 1 }}>
      <Autocomplete
        size="small"
        options={items.filter((i) => i.itemId !== selfId)}
        value={selected}
        inputValue={input}
        getOptionLabel={(o) => `${o.number} ${o.title}`}
        isOptionEqualToValue={(o, v) => o.itemId === v.itemId}
        onChange={(_, v) => {
          setSelected(v);
          setError("");
        }}
        onInputChange={(_, v) => {
          setInput(v);
          setSelected(null);
          setError("");
        }}
        onKeyDown={(e) => {
          if (e.key === "Enter") submit();
        }}
        renderInput={(params) => (
          <TextField
            {...params}
            label={t.item.dependencyPickLabel}
            placeholder={t.item.dependencyPickPlaceholder}
            error={!!error}
            helperText={error || hitText}
          />
        )}
        sx={{ width: 320 }}
      />

      <Button
        size="small"
        variant="contained"
        disabled={!selected}
        onClick={() => selected && onAdd(selected.itemId)}
        aria-label="确认添加依赖"
      >
        添加
      </Button>
    </Stack>
  );
}
