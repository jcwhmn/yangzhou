"use client";
// YPJ-320(spec 0197):详情右栏「标签」段——只读 chips;编辑态批量保存(与右栏其它即时保存控件不同,是有意的)。
// 词表外的名字由上行 onSaveLabels 负责先建(POST /api/attributes kind=label);本组件不碰 API。
import { useState } from "react";
import {
  Autocomplete,
  Box,
  Button,
  Chip,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { t } from "@/lib/texts";

/** YPJ-322(spec 0269 a):按中英文逗号拆分 + trim + 去空。 */
export function splitLabels(input: string): string[] {
  return input
    .split(/[,，]/)
    .map((s) => s.trim())
    .filter(Boolean);
}

/** YPJ-322(spec 0269 b):在用降序优先，其余字典序。 */
export function sortVocabByUsage(
  names: string[],
  usage: Record<string, number>,
): string[] {
  return [...names].sort(
    (x, y) => (usage[y] ?? 0) - (usage[x] ?? 0) || x.localeCompare(y),
  );
}

/** spec 0269 c:下拉哨兵——不匹配输入只出现这一项「+ 新建」，点它才进 draft。 */
const CREATE = "__create__";

export function LabelsSection({
  labels,
  vocab,
  onSave,
}: {
  labels: string[];
  vocab: string[]; // kind=label 词表
  onSave: (names: string[]) => Promise<void>;
}) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState<string[]>([]);
  // 输入框里尚未回车的文字:保存时一并收进(中文输入法下回车是「上屏」,MUI 组合期间不处理回车;或用户没按回车就点保存)
  const [pending, setPending] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  const start = () => {
    setDraft(labels);
    setPending("");
    setError("");
    setEditing(true);
  };
  const save = async () => {
    setSaving(true);
    setError("");
    try {
      await onSave([...draft, ...splitLabels(pending)]); // spec 0269 a:pending 整串拆分
      setPending("");
      setEditing(false);
    } catch (e) {
      setError(e instanceof Error ? e.message : "保存失败");
    } finally {
      setSaving(false);
    }
  };

  return (
    <Box sx={{ mt: 2 }} data-testid="labels-section">
      <Stack direction="row" alignItems="center" spacing={1}>
        <Typography variant="caption" color="text.secondary" sx={{ flex: 1 }}>
          {t.sidebar.labels}
        </Typography>
        {!editing ? (
          <Button
            size="small"
            onClick={start}
            aria-label={t.sidebar.labelsEdit}
          >
            {t.sidebar.labelsEdit}
          </Button>
        ) : (
          <>
            <Button
              size="small"
              variant="contained"
              disabled={saving}
              onClick={save}
              aria-label={t.sidebar.labelsSave}
            >
              {t.sidebar.labelsSave}
            </Button>
            <Button
              size="small"
              disabled={saving}
              onClick={() => setEditing(false)}
              aria-label={t.sidebar.labelsCancel}
            >
              {t.sidebar.labelsCancel}
            </Button>
          </>
        )}
      </Stack>
      {editing ? (
        <Autocomplete
          multiple
          freeSolo // 保持自由输入:save 收 pending(0197);词表外 Enter 由下方 defaultMuiPrevented 拦(0269 c)
          openOnFocus // 已有标签点开即选,不必打字(spec 0197 用户 11-30:已有标签最好是选的)
          disableCloseOnSelect
          disableClearable
          size="small"
          sx={{ mt: 0.5 }}
          aria-label={t.sidebar.labels}
          options={vocab}
          value={draft}
          inputValue={pending}
          onInputChange={(_, v) => setPending(v)}
          onChange={(_, v) => {
            // spec 0269 a/c:提交值统一拆逗号归一;CREATE 哨兵换成当前输入
            const create = (v as string[]).includes(CREATE);
            const next = (v as string[])
              .filter((x) => x !== CREATE)
              .flatMap(splitLabels);
            if (create) {
              const name = pending.trim();
              if (name && !next.includes(name)) next.push(name);
            }
            setDraft(next);
            setPending("");
          }}
          filterOptions={(options, state) => {
            const input = state.inputValue.trim();
            const matched = options.filter((o) =>
              o.toLowerCase().includes(input.toLowerCase()),
            );
            // spec 0269 c:词表外名字不直接可选，只给显式「+ 新建」入口
            return input && !vocab.includes(input)
              ? [...matched, CREATE]
              : matched;
          }}
          renderOption={(props, option) => (
            <li {...props} key={option}>
              {option === CREATE
                ? t.sidebar.labelsCreate(pending.trim())
                : option}
            </li>
          )}
          onKeyDown={(e) => {
            if (e.key === "Escape") return setEditing(false);
            if (e.nativeEvent.isComposing) return; // IME 上屏回车不处理
            if (e.key !== "Enter") return;
            const muiPrevented = e as unknown as {
              defaultMuiPrevented?: boolean;
            };
            if (/[,，]/.test(pending)) {
              // spec 0269 a:含逗号整串不走 MUI 提交,拆分进 draft
              e.preventDefault();
              muiPrevented.defaultMuiPrevented = true;
              const merged = [...draft];
              splitLabels(pending).forEach((s) => {
                if (!merged.includes(s)) merged.push(s);
              });
              setDraft(merged);
              setPending("");
              return;
            }
            const name = pending.trim();
            if (name && !vocab.includes(name)) {
              // spec 0269 c:词表外名字回车不建,须点「+ 新建」
              e.preventDefault();
              muiPrevented.defaultMuiPrevented = true;
            }
          }}
          renderInput={(params) => (
            <TextField
              {...params}
              placeholder={t.sidebar.labelsPlaceholder}
              slotProps={{
                htmlInput: {
                  ...params.inputProps,
                  "aria-label": t.sidebar.labels,
                },
              }}
            />
          )}
        />
      ) : (
        <Stack
          direction="row"
          spacing={0.5}
          useFlexGap
          flexWrap="wrap"
          sx={{ mt: 0.5 }}
        >
          {labels.length === 0 ? (
            <Typography variant="body2" color="text.disabled">
              —
            </Typography>
          ) : (
            labels.map((l) => (
              <Chip key={l} size="small" variant="outlined" label={l} />
            ))
          )}
        </Stack>
      )}
      {error && (
        <Typography variant="caption" color="error" role="alert">
          {error}
        </Typography>
      )}
    </Box>
  );
}
