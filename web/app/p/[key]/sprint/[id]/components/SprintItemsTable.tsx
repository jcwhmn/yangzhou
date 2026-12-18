"use client";

import {
  Chip,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
} from "@mui/material";
import Link from "next/link";
import { t } from "@/lib/texts";
import { AssignPopover } from "@/components/AssignPopover";
import { ItemCodeTrail } from "@/components/ItemCodeTrail";
import { type Item } from "../types";

/** SprintItemsTable(YPJ-252 自 page.tsx 搬出;指派变更经 onAssigneeChanged 回 page 重拉) */
export function SprintItemsTable({
  projectKey,

  groupId,

  items,

  onAssigneeChanged,
}: {
  projectKey: string;

  groupId: string;

  items: Item[];

  onAssigneeChanged: () => void;
}) {
  return (
    <TableContainer>
      <Table size="small">
        <TableHead>
          <TableRow>
            {["编号", "标题", "优先级", "状态", "负责人", "截止"].map((c) => (
              <TableCell key={c}>{c}</TableCell>
            ))}
          </TableRow>
        </TableHead>
        <TableBody>
          {items.map((it) => (
            <TableRow key={it.itemId} hover>
              <TableCell>
                <ItemCodeTrail
                  number={it.number}
                  selfHref={`/p/${projectKey}/i/${it.number}?from=sprint-${groupId}`}
                  parentNumber={it.parentNumber}
                  parentHref={
                    it.parentNumber
                      ? `/p/${projectKey}/i/${it.parentNumber}`
                      : undefined
                  }
                />
              </TableCell>
              <TableCell>
                <Link
                  prefetch={false}
                  href={`/p/${projectKey}/i/${it.number}?from=sprint-${groupId}`}
                >
                  <Typography variant="body2">{it.title}</Typography>
                </Link>
              </TableCell>
              <TableCell>{it.priority ?? "—"}</TableCell>
              <TableCell>{it.status}</TableCell>
              <TableCell>
                <AssignPopover
                  itemId={it.itemId}
                  assignee={it.assignee}
                  onChanged={onAssigneeChanged}
                >
                  {(onClick) => (
                    <Stack direction="row" spacing={0.5} alignItems="center">
                      <Chip
                        size="small"
                        variant="outlined"
                        label={
                          it.assignee ? `👤 ${it.assignee}` : t.assign.none
                        }
                        onClick={onClick}
                        sx={it.assignee ? undefined : { opacity: 0.55 }}
                      />
                      {/* YPJ-311(spec 0191):负责人停用标记 */}
                      {it.assignee && it.assigneeDisabled && (
                        <Chip
                          size="small"
                          color="error"
                          variant="outlined"
                          label={t.assign.assigneeDisabled}
                        />
                      )}
                    </Stack>
                  )}
                </AssignPopover>
              </TableCell>
              <TableCell>{it.dueDate ?? "—"}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </TableContainer>
  );
}
