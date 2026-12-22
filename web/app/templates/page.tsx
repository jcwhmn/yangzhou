"use client";

/** YPJ-648(spec 0394):内容模板管理页(admin only;页级守卫沿 members 先例 me.admin)。 */
import {
  Box,
  Button,
  Checkbox,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControlLabel,
  IconButton,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Tooltip,
  Typography,
} from "@mui/material";
import EditIcon from "@mui/icons-material/Edit";
import DeleteIcon from "@mui/icons-material/Delete";
import AddIcon from "@mui/icons-material/Add";
import { PageShell } from "@/components/PageShell";
import { Forbidden } from "@/components/Forbidden";
import ConfirmDialog from "@/app/members/ConfirmDialog";
import { Skeleton } from "@mui/material";
import { useCallback, useEffect, useState } from "react";
import {
  ApiError,
  createContentTemplate,
  deleteContentTemplate,
  listContentTemplates,
  updateContentTemplate,
  type ContentTemplate,
  type ContentTemplateInput,
} from "@/lib/api";
import { useMe } from "@/lib/me-store";
import { t } from "@/lib/texts";

const EMPTY_FORM: ContentTemplateInput & { templateId?: string } = {
  templateId: undefined,
  alias: "",
  name: "",
  content: "",
  sortOrder: 0,
  enabled: true,
};

export default function TemplatesPage() {
  const me = useMe();
  const [rows, setRows] = useState<ContentTemplate[]>([]);
  const [loadError, setLoadError] = useState("");
  const [form, setForm] = useState<typeof EMPTY_FORM | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [deleteTarget, setDeleteTarget] = useState<ContentTemplate | null>(
    null,
  );

  const isAdmin = me?.admin === true;

  const load = useCallback(async () => {
    if (!isAdmin) return; // 非 admin 不发任何请求(members 先例)
    try {
      setRows(await listContentTemplates());
      setLoadError("");
    } catch (e) {
      setLoadError(e instanceof Error ? e.message : t.templates.loadFailed);
    }
  }, [isAdmin]);

  useEffect(() => {
    load();
  }, [load]);

  function openCreate() {
    setFieldErrors({});
    setForm({ ...EMPTY_FORM });
  }

  function openEdit(row: ContentTemplate) {
    setFieldErrors({});
    setForm({
      templateId: row.templateId,
      alias: row.alias,
      name: row.name,
      content: row.content,
      sortOrder: row.sortOrder,
      enabled: row.enabled,
    });
  }

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (!form) return;
    setFieldErrors({});
    const body: ContentTemplateInput = {
      alias: form.alias.trim().toLowerCase(),
      name: form.name,
      content: form.content,
      sortOrder: form.sortOrder,
      enabled: form.enabled,
    };
    try {
      if (form.templateId) {
        await updateContentTemplate(form.templateId, body);
      } else {
        await createContentTemplate(body);
      }
      setForm(null);
      load();
    } catch (err) {
      if (err instanceof ApiError && err.fields) setFieldErrors(err.fields);
      else setFieldErrors({ alias: err instanceof Error ? err.message : "" });
    }
  }

  async function remove() {
    if (!deleteTarget) return;
    await deleteContentTemplate(deleteTarget.templateId);
    setDeleteTarget(null);
    load();
  }

  if (me === null)
    return (
      <PageShell>
        <Skeleton variant="rectangular" height={80} />
      </PageShell>
    );
  if (!me.admin) return <Forbidden />;

  return (
    <PageShell>
      <Stack spacing={2}>
        <Typography variant="h6">{t.templates.title}</Typography>
        <Typography variant="body2" color="text.secondary">
          {t.templates.subtitle}
        </Typography>
        <Box>
          <Button startIcon={<AddIcon />} onClick={openCreate}>
            {t.templates.create}
          </Button>
        </Box>
        {loadError && <Typography color="error">{loadError}</Typography>}
        <TableContainer>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>{t.templates.alias}</TableCell>
                <TableCell>{t.templates.name}</TableCell>
                <TableCell>{t.templates.enabled}</TableCell>
                <TableCell>{t.templates.sortOrder}</TableCell>
                <TableCell />
              </TableRow>
            </TableHead>
            <TableBody>
              {rows.map((row) => (
                <TableRow key={row.templateId}>
                  <TableCell>{row.alias}</TableCell>
                  <TableCell>{row.name}</TableCell>
                  <TableCell>
                    {row.enabled ? (
                      <Checkbox checked readOnly />
                    ) : (
                      <Checkbox checked={false} readOnly disabled />
                    )}
                  </TableCell>
                  <TableCell>{row.sortOrder}</TableCell>
                  <TableCell align="right">
                    <Tooltip title={t.templates.edit}>
                      <IconButton
                        aria-label={t.templates.edit}
                        onClick={() => openEdit(row)}
                      >
                        <EditIcon />
                      </IconButton>
                    </Tooltip>
                    <Tooltip title={t.templates.delete}>
                      <IconButton
                        aria-label={t.templates.delete}
                        onClick={() => setDeleteTarget(row)}
                      >
                        <DeleteIcon />
                      </IconButton>
                    </Tooltip>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      </Stack>

      <Dialog
        open={form !== null}
        onClose={() => setForm(null)}
        maxWidth="sm"
        fullWidth
      >
        {form && (
          <form onSubmit={submit}>
            <DialogTitle>
              {form.templateId ? t.templates.edit : t.templates.create}
            </DialogTitle>
            <DialogContent>
              <Stack spacing={2} sx={{ mt: 1 }}>
                <TextField
                  label={t.templates.alias}
                  value={form.alias}
                  onChange={(e) => setForm({ ...form, alias: e.target.value })}
                  helperText={fieldErrors.alias ?? t.templates.aliasHint}
                  error={!!fieldErrors.alias}
                  required
                />
                <TextField
                  label={t.templates.name}
                  value={form.name}
                  onChange={(e) => setForm({ ...form, name: e.target.value })}
                  required
                />
                <TextField
                  label={t.templates.content}
                  value={form.content}
                  onChange={(e) =>
                    setForm({ ...form, content: e.target.value })
                  }
                  helperText={fieldErrors.content}
                  error={!!fieldErrors.content}
                  multiline
                  minRows={5}
                  required
                />
                <Stack direction="row" spacing={2} alignItems="center">
                  <TextField
                    label={t.templates.sortOrder}
                    type="number"
                    value={form.sortOrder}
                    onChange={(e) =>
                      setForm({
                        ...form,
                        sortOrder: Number(e.target.value) || 0,
                      })
                    }
                    sx={{ width: 120 }}
                  />
                  <FormControlLabel
                    control={
                      <Checkbox
                        checked={form.enabled}
                        onChange={(e) =>
                          setForm({ ...form, enabled: e.target.checked })
                        }
                      />
                    }
                    label={t.templates.enabled}
                  />
                </Stack>
              </Stack>
            </DialogContent>
            <DialogActions>
              <Button onClick={() => setForm(null)}>{t.markdown.cancel}</Button>
              <Button type="submit" variant="contained">
                {t.templates.saved}
              </Button>
            </DialogActions>
          </form>
        )}
      </Dialog>

      {deleteTarget !== null && (
        <ConfirmDialog
          title={t.templates.delete}
          body={
            deleteTarget ? t.templates.deleteConfirm(deleteTarget.name) : ""
          }
          confirmLabel={t.templates.delete}
          danger
          onClose={() => setDeleteTarget(null)}
          onSubmit={remove}
        />
      )}
    </PageShell>
  );
}
