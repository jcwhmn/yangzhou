// YPJ-257 页面重构(纯结构):子条目域状态与动作自 page 下沉
// schedule/clearSchedule:YPJ-218(spec 0139)迁移定案②——父自有时间线承接给新子后清父时间线
// YPJ-384(spec 0260):编号直达关联已有 item + 未命中拒绝(绝不静默新建)+ 换父确认
import { useCallback, useEffect, useState } from "react";

import { api } from "@/lib/api";
import {
  matchNumber,
  numberPrefix,
  parseNumberInput,
} from "@/lib/subitemNumber";

import type { SubitemIndex } from "../types";

import { PREFETCH_WAIT } from "./prefetch";

export function useSubitems(
  itemId: string,
  key: string,
  itemTitle: string,
  schedule: { startDate: string; dueDate: string },
  clearSchedule: () => void,
  setError: (msg: string) => void,
  reloadItem: () => Promise<void>,
  parentSprintStatus: string | null,
  texts: {
    subNumberNotFound: (number: string) => string;
    subAlreadyChild: string;
  },
  // YPJ-255 约定(spec 0260 追记):立项必填预估项目不挡,顺势录入——子条目 POST 顺带预选中档预估
  estimate: { value: string; unit: string } | null,
  /** YPJ-580 S3(spec 0344):聚合首屏带入的子条目段 = 项目全量 6 字段投影(未到传 PREFETCH_WAIT,undefined = 自己拉)
   *
   * 需要全量而不只是本票的子:编号直达(YPJ-384)要命中项目任一票,完成前子树处置(spec 0247)要算的也是全量子树。 */
  initial?: SubitemIndex[] | typeof PREFETCH_WAIT,
) {
  const [subitems, setSubitems] = useState<SubitemIndex[] | null>(null);

  // spec 0247(YPJ-161):详情页完成处置需全量列表算阻塞子树(聚合 subitems 段本就是全量,零额外请求)
  const [allItems, setAllItems] = useState<SubitemIndex[]>([]);

  const [newSubTitle, setNewSubTitle] = useState("");

  // 已有子的父不持有自有时间线:时间线框禁用(spec 0139 定案)
  const timelineLocked = (subitems ?? []).length > 0;

  // YPJ-384:编号栏与 inline 提示
  const [newSubNumber, setNewSubNumber] = useState("");
  const [numberHint, setNumberHint] = useState<string | null>(null);

  // YPJ-384:换父确认弹窗(命中 item 已挂别的父)
  const [parentMoveTarget, setParentMoveTarget] = useState<SubitemIndex | null>(
    null,
  );

  // YPJ-407:移出子条目确认(只解父子,子升为顶层)
  const [detachTarget, setDetachTarget] = useState<SubitemIndex | null>(null);

  const [subPolicyDialog, setSubPolicyDialog] = useState(false); // YPJ-218 spec 0139:加子时父自有时间线策略

  const numberInput = parseNumberInput(newSubNumber, numberPrefix(key));

  // 命中只用全量列表客户端算(零新请求);命中即回填标题,不禁用按钮(存在性判定延迟到 click,spec 0260 A4 注)
  const numberHit =
    numberInput.state === "ok"
      ? matchNumber(allItems, numberInput.number)
      : null;

  // 父组籍终态 → 禁止加子(spec 0260 A11;后端 409 为同一信号的显式兜底)
  const parentGroupFinal =
    parentSprintStatus === "completed" || parentSprintStatus === "cancelled";

  // 命中 item 是否为当前条目的祖先(第三轮拍板:严格禁止,前端预检禁用;后端 ensureNoCycle 仍为兑底)
  // allItems 含全量 parentItemId,从当前 item 沿父链上溯,链上碰到命中项即祖先;防脏数据死循环 → 上限 = 列表长度
  const numberHitAncestor = (() => {
    if (!numberHit || numberHit.itemId === itemId) return false;
    const byId = new Map(allItems.map((i) => [i.itemId, i]));
    let cursor: string | null = itemId;
    for (let n = 0; n <= allItems.length && cursor != null; n++) {
      cursor = byId.get(cursor)?.parentItemId ?? null;
      if (cursor != null && cursor === numberHit.itemId) return true;
    }
    return false;
  })();

  // YPJ-84:子条目 = 直接 children,复用全量列表客户端过滤(spec 0071);YPJ-580 S3:全量由聚合端点带入
  useEffect(() => {
    if (initial === PREFETCH_WAIT) return;
    if (initial !== undefined) {
      setAllItems(initial);
      setSubitems(initial.filter((i) => i.parentItemId === itemId));
      return;
    }
    if (!itemId) return;
    (async () => {
      try {
        // 兜底(页面总是传 initial):旧路径拉全量 ItemDto,只用到投影里的 6 字段
        const list = await api<SubitemIndex[]>(`/api/projects/${key}/items`);
        setAllItems(list);
        setSubitems(list.filter((i) => i.parentItemId === itemId));
      } catch {
        // 同依赖区:页签内列表,加载失败静默
      }
    })();
  }, [key, itemId, initial]);

  const createSubitem = useCallback(
    async (title: string) => {
      try {
        // YPJ-384:POST 不再传 sprintId——组籍由后端按父派生(调用方不传,角色无关)
        // YPJ-255 约定:必填预估项目顺势录入缺省中档(同步板快创建,不挡)
        await api(`/api/projects/${key}/items`, {
          method: "POST",

          body: JSON.stringify(
            estimate
              ? {
                  title,
                  parentItemId: itemId,
                  estimateValue: estimate.value,
                  estimateUnit: estimate.unit,
                }
              : { title, parentItemId: itemId },
          ),
        });

        setNewSubTitle("");
        setNewSubNumber("");
        setNumberHint(null);

        await reloadItem();
      } catch (e) {
        setError(e instanceof Error ? e.message : "创建失败");
      }
    },
    [itemId, key, reloadItem, setError, estimate],
  );

  // YPJ-384:命中已有 item → PATCH 改挂为当前条目子(组籍不动,spec 0260 G1–G4)
  const linkSubitem = useCallback(
    async (target: SubitemIndex) => {
      try {
        await api(`/api/items/${target.itemId}`, {
          method: "PATCH",
          body: JSON.stringify({ parentItemId: itemId }),
        });
        setNewSubTitle("");
        setNewSubNumber("");
        setNumberHint(null);
        await reloadItem();
      } catch (e) {
        setError(e instanceof Error ? e.message : "关联失败");
      }
    },
    [itemId, reloadItem, setError],
  );

  const addSubitem = useCallback(async () => {
    // 真值表 A1–A11(spec 0260):编号侧优先于标题侧
    if (numberInput.state === "invalid") return; // A3:按钮本已禁用,兜底
    if (numberInput.state === "ok") {
      if (numberHint) {
        setNumberHint(texts.subNumberNotFound(numberInput.number));
        return; // A4:拒绝,不发请求、不新建
      }
      const hit = numberHit;
      if (!hit) {
        setNumberHint(texts.subNumberNotFound(numberInput.number));
        return; // A4(列表滞后兜底)
      }
      if (hit.itemId === itemId) return; // A5:按钮本已禁用,兜底
      if (numberHitAncestor) return; // A6(第三轮拍板):祖先严格禁止,按钮已禁用,回调兜底
      if (hit.parentItemId === itemId) {
        setNewSubTitle("");
        setNewSubNumber("");
        setNumberHint(texts.subAlreadyChild);
        return; // A7:已在当前条目下
      }
      if (hit.parentItemId) {
        setParentMoveTarget(hit); // A8:已挂别的父 → 弹确认
        return;
      }
      await linkSubitem(hit); // A9:无父直接关联
      return;
    }
    // 编号空:A2 新建(现状路径);父组终态时按钮已禁用,后端 409 兜底
    if (!newSubTitle.trim()) return; // A1:按钮本已禁用,兜底
    if (
      (subitems ?? []).length === 0 &&
      (schedule.startDate || schedule.dueDate)
    ) {
      setSubPolicyDialog(true);
      return;
    }
    await createSubitem(newSubTitle.trim());
  }, [
    createSubitem,
    newSubTitle,
    numberHit,
    numberHint,
    numberInput,
    schedule.startDate,
    schedule.dueDate,
    subitems,
    texts,
    numberHitAncestor,
  ]);

  // 定案②迁移:子「{父标题}·原排期」承接父原时间线(POST 后 PATCH 补日期),父清空后再建新子
  const addSubitemWithPolicy = useCallback(
    async (policy: "ignore" | "migrate") => {
      setSubPolicyDialog(false);
      const title = newSubTitle.trim();
      if (!title) return;

      try {
        if (policy === "migrate") {
          const legacy = (await api<{ itemId: string }>(
            `/api/projects/${key}/items`,
            {
              method: "POST",
              body: JSON.stringify(
                estimate
                  ? {
                      title: `${itemTitle}·原排期`,
                      parentItemId: itemId,
                      estimateValue: estimate.value,
                      estimateUnit: estimate.unit,
                    }
                  : { title: `${itemTitle}·原排期`, parentItemId: itemId },
              ),
            },
          )) as { itemId: string };
          await api(`/api/items/${legacy.itemId}`, {
            method: "PATCH",
            body: JSON.stringify({
              startDate: schedule.startDate,
              dueDate: schedule.dueDate,
            }),
          });
        }
        await api(`/api/items/${itemId}`, {
          method: "PATCH",
          body: JSON.stringify({ startDate: "", dueDate: "" }),
        });
        clearSchedule();
        await createSubitem(title); // 内含 reloadItem(重拉聚合),不再单独回刷
      } catch (e) {
        setError(e instanceof Error ? e.message : "创建失败");
      }
    },
    [
      clearSchedule,
      createSubitem,
      itemTitle,
      itemId,
      key,
      newSubTitle,
      schedule.dueDate,
      schedule.startDate,
      setError,
      estimate,
    ],
  );

  const clearNumber = useCallback(() => {
    setNewSubNumber("");
    setNumberHint(null);
  }, []);

  // A8 确认:把候选从旧父移到本条目下
  const confirmParentMove = useCallback(async () => {
    const target = parentMoveTarget;
    setParentMoveTarget(null);
    if (target) await linkSubitem(target);
  }, [linkSubitem, parentMoveTarget]);

  // YPJ-407(spec 0267):确认移出——DELETE /api/items/{id}/parent 幂等;组籍/状态/排期不动
  const confirmDetach = useCallback(async () => {
    const target = detachTarget;
    setDetachTarget(null);
    if (!target) return;
    try {
      await api(`/api/items/${target.itemId}/parent`, { method: "DELETE" });
      await reloadItem();
    } catch (e) {
      setError(e instanceof Error ? e.message : "移出失败");
    }
  }, [detachTarget, reloadItem, setError]);

  return {
    subitems,
    allItems,
    newSubTitle,
    setNewSubTitle,
    subPolicyDialog,
    setSubPolicyDialog,
    timelineLocked,
    addSubitem,
    addSubitemWithPolicy,
    // YPJ-384
    newSubNumber,
    setNewSubNumber,
    clearNumber,
    numberInput,
    numberHit,
    numberHint,
    setNumberHint,
    parentGroupFinal,
    numberHitAncestor,
    parentMoveTarget,
    setParentMoveTarget,
    confirmParentMove,
    linkSubitem,
    detachTarget,
    setDetachTarget,
    confirmDetach,
  };
}
