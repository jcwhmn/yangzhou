"use client";

// spec 0247(YPJ-161):完成父 item 前的处置确认——未完成子条目树将升为顶层、状态不变;
// Done 子树留在原父下作历史。后端同规则严格校验(缺省 409),本弹窗是它的确认面。
import {
  Alert,
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  List,
  ListItem,
  Stack,
  Typography,
} from "@mui/material";
import { t } from "@/lib/texts";

export type ParentDispositionRow = {
  number: string;
  title: string;
  status: string;
  subtreeCount: number;
};

export default function ParentDispositionDialog({
  open,
  parentNumber,
  rows,
  doneKept = 0,
  error = "",
  onCancel,
  onConfirm,
}: {
  open: boolean;
  parentNumber: string;
  rows: ParentDispositionRow[];
  /** 留在原父下的已完成直接子数(只为说明,0 = 不显示该行) */
  doneKept?: number;
  error?: string;
  onCancel: () => void;
  onConfirm: () => void;
}) {
  return (
    <Dialog open={open} onClose={onCancel} maxWidth="xs" fullWidth>
      <DialogTitle>{t.parentDisposition.title(parentNumber)}</DialogTitle>
      <DialogContent>
        <Stack spacing={1.5} sx={{ pt: 1 }}>
          {error && <Alert severity="error">{error}</Alert>}
          <Typography variant="body2" color="text.secondary">
            {t.parentDisposition.lead(rows.length)}
          </Typography>
          <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
            <li>
              <Typography variant="body2">
                {t.parentDisposition.keepStatus}
              </Typography>
            </li>
            <li>
              <Typography variant="body2">
                {t.parentDisposition.keepSubtree}
              </Typography>
            </li>
          </Box>
          <List dense data-testid="parent-disposition-rows">
            {rows.map((r) => (
              <ListItem key={r.number} disableGutters>
                <Stack direction="row" spacing={1} alignItems="center">
                  <Typography variant="body2" sx={{ fontWeight: 600 }}>
                    {r.number}
                  </Typography>
                  <Typography variant="body2" noWrap sx={{ maxWidth: 140 }}>
                    {r.title}
                  </Typography>
                  <Chip size="small" label={r.status} />
                  {r.subtreeCount > 0 && (
                    <Typography variant="caption" color="text.secondary">
                      {t.parentDisposition.rowSubtree(r.subtreeCount)}
                    </Typography>
                  )}
                </Stack>
              </ListItem>
            ))}
          </List>
          {doneKept > 0 && (
            <Typography variant="caption" color="text.secondary">
              {t.parentDisposition.doneStays(doneKept)}
            </Typography>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onCancel}>{t.parentDisposition.cancel}</Button>
        <Button
          variant="contained"
          onClick={onConfirm}
          data-testid="parent-disposition-confirm"
        >
          {t.parentDisposition.confirm}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
