"use client";

import ClearIcon from "@mui/icons-material/Clear";
import LinkOffIcon from "@mui/icons-material/LinkOff";
import {
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  IconButton,
  InputAdornment,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import Link from "next/link";
import { type NumberInput } from "@/lib/subitemNumber";
import { type SubitemIndex } from "../types";

/** SubitemsBlock(YPJ-251 自 page.tsx 搬出;直排区块+YPJ-218 策略弹窗随迁,态留 page(动作/主表单共用),动作回调上行,testids 保留)
 * YPJ-384(spec 0260):编号|标题|添加 三控件——编号命中回填只读,未命中点击拒绝,绝不静默新建 */
export function SubitemsBlock({
  projectKey,

  subitems,

  newSubTitle,

  onSubTitleChange,

  onAdd,

  policyOpen,

  onPolicyClose,

  onPolicyIgnore,

  onPolicyMigrate,

  // YPJ-384
  texts,

  numberPrefix,

  newSubNumber,

  onSubNumberChange,

  onClearNumber,

  numberInput,

  numberHitTitle,

  numberHitSelf,

  numberHitAncestor,

  numberHint,

  parentGroupFinal,

  moveFromNumber,

  onMoveConfirm,

  onMoveClose,

  // YPJ-407:移出子条目(只解父子)
  detachNumber,

  onDetach,

  onDetachConfirm,

  onDetachClose,
}: {
  projectKey: string;

  subitems: SubitemIndex[] | null;

  newSubTitle: string;

  onSubTitleChange: (v: string) => void;

  onAdd: () => void;

  policyOpen: boolean;

  onPolicyClose: () => void;

  onPolicyIgnore: () => void;

  onPolicyMigrate: () => void;

  texts: {
    subNumberHint: (number: string) => string;
    subAlreadyChild: string;
    subMoveTitle: string;
    subMoveConfirm: (from: string) => string;
    subMove: string;
    subParentGroupFinal: string;
    subNumberInvalid: string;
    subNumberPriority: string;
    subNumberAncestor: string;
    subClearNumber: string;
    subClearTitle: string;
    subDetach: string;
    subDetachTitle: string;
    subDetachConfirm: (number: string) => string;
  };

  numberPrefix: string;

  newSubNumber: string;

  onSubNumberChange: (v: string) => void;

  onClearNumber: () => void;

  numberInput: NumberInput;

  numberHitTitle: string | null;

  numberHitSelf: boolean;

  numberHitAncestor: boolean;

  numberHint: string | null;

  parentGroupFinal: boolean;

  moveFromNumber: string | null;

  onMoveConfirm: () => void;

  onMoveClose: () => void;

  detachNumber: string | null;

  onDetach: (item: SubitemIndex) => void;

  onDetachConfirm: () => void;

  onDetachClose: () => void;
}) {
  // 禁用规则按路径拆开(spec 0260 §4 + A11/G4):父组终态只挡「新建」路径——关联已有 item 只动 parent 不动组,终态组存量 item 仍可被挂(G4)
  const disabled =
    numberInput.state === "empty"
      ? !newSubTitle.trim() || parentGroupFinal
      : numberInput.state === "invalid" || numberHitSelf || numberHitAncestor;

  const hitNumber =
    numberInput.state === "ok"
      ? numberInput.number
      : newSubNumber.trim().toUpperCase();

  return (
    <>
      <Box sx={{ mt: 3 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>
          子条目
        </Typography>

        {(subitems ?? []).length === 0 ? (
          <Typography variant="caption" color="text.secondary">
            (无子条目)
          </Typography>
        ) : (
          <Stack spacing={0.5}>
            {(subitems ?? []).map((s) => (
              <Stack
                key={s.itemId}
                direction="row"
                spacing={1}
                alignItems="center"
              >
                <Chip size="small" variant="outlined" label={s.number} />

                <Link prefetch={false} href={`/p/${projectKey}/i/${s.number}`}>
                  <Typography variant="body2" noWrap sx={{ maxWidth: 360 }}>
                    {s.title}
                  </Typography>
                </Link>

                <Chip
                  size="small"
                  label={s.status}
                  color={s.overdue ? "error" : "default"}
                />

                {/* YPJ-407:移出子条目(只解父子,子升为顶层) */}
                <IconButton
                  size="small"
                  aria-label={`${texts.subDetach}:${s.number}`}
                  onClick={() => onDetach(s)}
                >
                  <LinkOffIcon fontSize="small" />
                </IconButton>
              </Stack>
            ))}
          </Stack>
        )}

        <Stack direction="row" spacing={1} alignItems="center" sx={{ mt: 1 }}>
          <TextField
            size="small"
            placeholder={`${numberPrefix}-`}
            value={newSubNumber}
            onChange={(e) => onSubNumberChange(e.target.value)}
            error={numberInput.state === "invalid"}
            helperText={
              numberInput.state === "invalid"
                ? texts.subNumberInvalid
                : undefined
            }
            sx={{ width: 140 }}
            data-testid="sub-number"
            slotProps={{
              input: {
                endAdornment: newSubNumber ? (
                  <InputAdornment position="end">
                    <IconButton
                      size="small"
                      aria-label={texts.subClearNumber}
                      onClick={onClearNumber}
                    >
                      <ClearIcon fontSize="small" />
                    </IconButton>
                  </InputAdornment>
                ) : undefined,
              },
            }}
          />

          <TextField
            size="small"
            placeholder="加一个子条目…"
            value={numberHitTitle ?? newSubTitle}
            onChange={(e) => onSubTitleChange(e.target.value)}
            sx={{ width: 300 }}
            slotProps={{
              input: {
                // 拍板 C(spec 0260 A2注/A10注):编号非空即锁标题,规则可见
                readOnly: numberInput.state !== "empty",
                endAdornment:
                  numberInput.state === "empty" && newSubTitle ? (
                    <InputAdornment position="end">
                      <IconButton
                        size="small"
                        aria-label={texts.subClearTitle}
                        onClick={() => onSubTitleChange("")}
                      >
                        <ClearIcon fontSize="small" />
                      </IconButton>
                    </InputAdornment>
                  ) : undefined,
              },
            }}
          />

          <Button
            size="small"
            variant="outlined"
            onClick={onAdd}
            disabled={disabled}
          >
            添加
          </Button>
        </Stack>

        {parentGroupFinal && numberInput.state === "empty" ? (
          <Typography
            variant="caption"
            color="text.secondary"
            sx={{ display: "block" }}
          >
            {texts.subParentGroupFinal}
          </Typography>
        ) : numberHint ? (
          // 点击后的红字错误(未找到/已是子)优先于常驻 caption——否则被「编号优先」吞掉(A104:错误信息必须显出来)
          <Typography variant="caption" color="error" sx={{ display: "block" }}>
            {numberHint}
          </Typography>
        ) : numberHitAncestor ? (
          <Typography variant="caption" color="error" sx={{ display: "block" }}>
            {texts.subNumberAncestor}
          </Typography>
        ) : numberHitTitle !== null ? (
          <Typography
            variant="caption"
            color="text.secondary"
            sx={{ display: "block" }}
          >
            {texts.subNumberHint(hitNumber)}
            <Button
              size="small"
              onClick={onClearNumber}
              sx={{ minWidth: 0, px: 0.5 }}
            >
              清空
            </Button>
          </Typography>
        ) : numberInput.state !== "empty" ? (
          <Typography
            variant="caption"
            color="text.secondary"
            sx={{ display: "block" }}
          >
            {texts.subNumberPriority}
          </Typography>
        ) : (
          numberHint && (
            <Typography
              variant="caption"
              color="error"
              sx={{ display: "block" }}
            >
              {numberHint}
            </Typography>
          )
        )}
      </Box>

      {/* YPJ-218 spec 0139:加子时父自有时间线策略(默认迁移) */}
      <Dialog open={policyOpen} onClose={onPolicyClose}>
        <DialogTitle>父 item 已有自己的时间线</DialogTitle>
        <DialogContent>
          <Typography variant="body2" color="text.secondary">
            父 item 的起止时间将让给子项汇总。选择如何处置原有时间线:
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={onPolicyClose}>取消</Button>
          <Button onClick={onPolicyIgnore} data-testid="sub-policy-ignore">
            忽略原时间线
          </Button>
          <Button
            variant="contained"
            onClick={onPolicyMigrate}
            data-testid="sub-policy-migrate"
          >
            迁移为新子项(推荐)
          </Button>
        </DialogActions>
      </Dialog>

      {/* YPJ-384 A8:候选已挂别的父 → 确认移动 */}
      <Dialog open={moveFromNumber !== null} onClose={onMoveClose}>
        <DialogTitle>{texts.subMoveTitle}</DialogTitle>
        <DialogContent>
          <Typography variant="body2" color="text.secondary">
            {texts.subMoveConfirm(moveFromNumber ?? "")}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={onMoveClose}>取消</Button>
          <Button
            variant="contained"
            onClick={onMoveConfirm}
            data-testid="sub-parent-move-confirm"
          >
            {texts.subMove}
          </Button>
        </DialogActions>
      </Dialog>
      {/* YPJ-407:移出子条目确认——父变回普通条目,时间线需自行补填(2026-12-09 拍板 A) */}
      <Dialog open={detachNumber !== null} onClose={onDetachClose}>
        <DialogTitle>{texts.subDetachTitle}</DialogTitle>
        <DialogContent>
          <Typography variant="body2" color="text.secondary">
            {texts.subDetachConfirm(detachNumber ?? "")}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={onDetachClose}>取消</Button>
          <Button
            variant="contained"
            onClick={onDetachConfirm}
            data-testid="sub-detach-confirm"
          >
            {texts.subDetach}
          </Button>
        </DialogActions>
      </Dialog>
    </>
  );
}
