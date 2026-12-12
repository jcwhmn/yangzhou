#!/usr/bin/env node
// dev 演示项目 ACME 种子数据(YPJ-460/spec 0285):只写 dev(8081)演示库,幂等重建,供 README/手册截图。
// 用法: node dev-seed-acme.mjs [--server http://localhost:8081] [--token <t>] [--today yyyy-MM-dd]
import { readFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { homedir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import process from "node:process";

export const PROJECT_KEY = "ACME";
export const PROJECT_NAME = "示例产品 ACME";
export const SPRINT_TYPE = "sprint";

/** 词表(workspace 级,6 条;名字即需求/能力引用的键)。 */
export const ATTRIBUTES = [
  { name: "后端开发", kind: "skill", leveled: true },
  { name: "前端开发", kind: "skill", leveled: true },
  { name: "数据库", kind: "skill", leveled: true },
  { name: "测试", kind: "skill", leveled: true },
  { name: "部署", kind: "skill", leveled: false },
  { name: "性能", kind: "label", leveled: false },
  { name: "安全", kind: "label", leveled: false },
];

/** 虚拟成员(level=null → 未评级 / presence)。 */
export const MEMBERS = [
  { displayName: "张三", caps: { 后端开发: 4, 前端开发: 3 } },
  { displayName: "李四", caps: { 后端开发: 3, 前端开发: 4, 部署: null } },
  { displayName: "王五", caps: { 后端开发: 2 } },
];

/** 被截图者(当前登录人)的能力:让判定三态与红黄绿都有样本。 */
export const SELF_CAPS = { 后端开发: 3, 前端开发: null };

/**
 * Item 计划表。`days`/`dueDays` 相对今天;`req` = [属性名, 最低等级|null]。
 * 判定列注释是对 SELF_CAPS 的预期,供人工复核(不是程序断言)。
 */
export const ITEMS = [
  { key: "epic", title: "示例产品 ACME v1", type: "goal", status: "In Progress", start: -7, due: 7, req: [["后端开发", 3]], labels: ["性能"], assigned: true },
  { key: "order", title: "订单下单流程", parent: "epic", status: "In Progress", start: -6, due: 2, req: [["后端开发", 3], ["前端开发", 2]], assigned: true, sprint: 1 },
  { key: "pay", title: "支付联调", parent: "epic", status: "In Progress", start: -4, due: -2, req: [["后端开发", 3], ["数据库", 2]], assigned: true, sprint: 1 },
  { key: "report", title: "报表导出", parent: "epic", status: "Done", start: -7, due: -1, req: [["后端开发", 1]], assigned: true, sprint: 1 },
  { key: "admin", title: "管理后台列表", status: "To Do", start: 1, due: 5, req: [["前端开发", 2]], assigned: true },
  { key: "perf", title: "性能压测", status: "In Review", start: -2, due: 4, req: [["后端开发", 4]], labels: ["性能", "安全"], assigned: true },
  { key: "gray", title: "灰度发布", status: "To Do", start: 8, due: 12, req: [["部署", null], ["后端开发", 2]], sprint: 2 },
  { key: "draft", title: "待删草稿", status: "To Do", start: 0, due: 1, req: [] },
];

/** 迭代(票面:迭代 1 = 今天 −7 ~ 今天 +7;迭代 2 = 往后)。 */
export const SPRINTS = [
  { n: 1, name: "迭代 1", start: -7, end: 7, members: ["order", "pay", "report"] },
  { n: 2, name: "迭代 2", start: 8, end: 21, members: ["gray"] },
];

/** 工时:跨天补录(item → [天偏移, 起时分, 结束时分, 备注])。 */
export const TIME_ENTRIES = {
  order: [
    [-3, "09:30", "11:00", "拆下单接口"],
    [-2, "14:00", "16:00", "联调库存扣减"],
    [-1, "10:00", "11:00", "补异常分支"],
  ],
  pay: [
    [-5, "15:00", "15:45", "对齐支付网关参数"],
    [-2, "13:30", "15:00", "回调验签"],
  ],
};

/** yyyy-MM-dd(今天 + offset 天,本地时区)。 */
export function day(today, offset = 0) {
  const d = new Date(today.getFullYear(), today.getMonth(), today.getDate() + offset);
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** 本地「yyyy-MM-dd HH:mm」→ ISO-8601 Z(后端只收带时区的 ISO-8601)。 */
export function localStamp(today, offset, hhmm) {
  const [h, m] = hhmm.split(":").map(Number);
  const d = new Date(today.getFullYear(), today.getMonth(), today.getDate() + offset, h, m);
  return d.toISOString();
}

/** 只写 dev:localhost/127.0.0.1:8081;其余(prod 8080 / test 8082 / 远程)一律拒。 */
export function assertDevTarget(server) {
  let url;
  try {
    url = new URL(server);
  } catch {
    throw new Error(`--server 不是合法 URL:${server}`);
  }
  const local = url.hostname === "localhost" || url.hostname === "127.0.0.1";
  if (!local || url.port !== "8081") {
    throw new Error(
      `本脚本只写 dev 演示库(8081,库 yangzhou_dev),拒绝目标 ${server}。prod=8080 / test=8082 均不可写。`,
    );
  }
}

/** 按 name/displayName 找已有词表/成员(幂等:复用而非重复创建)。 */
export function pickByName(rows, field, name) {
  return rows.find((r) => r[field] === name) ?? null;
}

function session(file) {
  const cfg = JSON.parse(readFileSync(file, "utf8"));
  if (!cfg.token) throw new Error(`会话文件缺 token:${file}`);
  return cfg;
}

function api(server, token) {
  async function call(method, path, body) {
    const res = await fetch(server + path, {
      method,
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const text = await res.text();
    if (!res.ok) throw new Error(`${method} ${path} → ${res.status} ${text}`);
    return text ? JSON.parse(text) : null;
  }
  return {
    get: (p) => call("GET", p),
    // 404 当"本来就没有"(幂等重建)
    del: async (p) => {
      try {
        return await call("DELETE", p);
      } catch (e) {
        if (String(e.message).includes("→ 404")) return null;
        throw e;
      }
    },
    post: (p, b) => call("POST", p, b ?? {}),
    put: (p, b) => call("PUT", p, b ?? {}),
    patch: (p, b) => call("PATCH", p, b ?? {}),
  };
}

/** 幂等重建第一步:删旧 ACME。release 有挂接 item 时拒删,故先逐项摘除。
 * (产品缺陷:删项目不清 release → 409 fk_release_project;见 YPJ-461,此处不起 SQL 绕) */
async function resetProject(c) {
  const exists = (await c.get("/api/projects")).some((p) => p.key === PROJECT_KEY);
  if (!exists) return;
  for (const rel of await c.get(`/api/projects/${PROJECT_KEY}/releases`)) {
    if (rel.status === "released") throw new Error("ACME 里有已发布的 release(历史保留不可删),无法重建;请人工处理");
    for (const it of await c.get(`/api/projects/${PROJECT_KEY}/items`)) {
      const m = await c.get(`/api/items/${it.itemId}/release-membership`);
      if (m.releaseId === rel.releaseId) {
        await c.put(`/api/items/${it.itemId}/release-membership`, { releaseId: null });
      }
    }
    await c.del(`/api/projects/${PROJECT_KEY}/releases/${rel.releaseId}`);
  }
  await c.del(`/api/projects/${PROJECT_KEY}`);
}

/** 把「站会昨日完成」所需的 status_changed 活动回拨到昨天:站会按自然日筛活动,API 无法指定活动时间。 */
function backdateDoneActivity(itemId, when) {
  const sql =
    "UPDATE item_activity SET created_at = '" +
    when +
    "' WHERE id = (SELECT id FROM item_activity WHERE item_object_id = '" +
    itemId +
    "' AND kind = 'status_changed' ORDER BY created_at DESC LIMIT 1)";
  execFileSync("docker", ["exec", "postgres", "psql", "-U", "postgres", "-d", "yangzhou_dev", "-c", sql], {
    stdio: "pipe",
  });
}

export async function seed({ server, token, today }) {
  assertDevTarget(server);
  const c = api(server, token);
  const log = (m) => console.log(`  ${m}`);

  const attrByName = new Map();
  for (const a of await c.get("/api/attributes")) attrByName.set(a.name, a);
  for (const want of ATTRIBUTES) {
    const found = attrByName.get(want.name);
    if (found) {
      if (found.kind !== want.kind || found.leveled !== want.leveled) {
        throw new Error(
          `词表「${want.name}」已存在但形状不同(现 kind=${found.kind} leveled=${found.leveled},期望 kind=${want.kind} leveled=${want.leveled});不静默改共享词表,请人工处理。`,
        );
      }
      continue;
    }
    attrByName.set(want.name, await c.post("/api/attributes", want));
  }
  log(`词表就绪:${ATTRIBUTES.map((a) => a.name).join(" / ")}`);

  const memberByName = new Map((await c.get("/api/members")).map((m) => [m.displayName, m]));
  const self = await c.get("/api/members/me"); // 被截图者:指派/站会都按它算
  for (const m of MEMBERS) {
    if (!memberByName.has(m.displayName)) {
      memberByName.set(m.displayName, await c.post("/api/members", { displayName: m.displayName }));
    }
    const member = memberByName.get(m.displayName);
    for (const [attribute, level] of Object.entries(m.caps)) {
      await c.put(`/api/members/${member.memberId}/capabilities`, { attribute, level });
    }
  }
  for (const [attribute, level] of Object.entries(SELF_CAPS)) {
    await c.put("/api/capabilities", { attribute, level });
  }
  log(`成员就绪:${MEMBERS.map((m) => m.displayName).join(" / ")} + 登录人能力`);

  await resetProject(c);
  const project = await c.post("/api/projects", { key: PROJECT_KEY, name: PROJECT_NAME });
  const statusId = new Map(project.statuses.map((s) => [s.name, s.statusId]));
  log(`项目重建:${PROJECT_KEY}(${project.statuses.map((s) => s.name).join(" / ")})`);

  for (const m of MEMBERS) {
    await c.post(`/api/projects/${PROJECT_KEY}/members`, { memberId: memberByName.get(m.displayName).memberId });
  }

  // YPJ-165 后新项目无内建组类型:sprint 由项目自配(timed=true,level 1 自动补位)
  const types = await c.get(`/api/projects/${PROJECT_KEY}/group-types`);
  if (!types.some((t) => t.typeKey === SPRINT_TYPE)) {
    await c.post(`/api/projects/${PROJECT_KEY}/group-types`, {
      typeKey: SPRINT_TYPE,
      name: "Sprint",
      timed: true,
    });
  }

  const sprintId = new Map();
  for (const s of SPRINTS) {
    const g = await c.post(`/api/projects/${PROJECT_KEY}/groups`, {
      typeKey: SPRINT_TYPE,
      name: s.name,
      startDate: day(today, s.start),
      endDate: day(today, s.end),
    });
    sprintId.set(s.n, g.groupId);
  }
  log(`迭代就绪:${SPRINTS.map((s) => s.name).join(" / ")}`);

  const itemId = new Map();
  for (const it of ITEMS) {
    const created = await c.post(`/api/projects/${PROJECT_KEY}/items`, {
      title: it.title,
      type: it.type ?? "task",
      parentItemId: it.parent ? itemId.get(it.parent) : undefined,
      requirements: it.req.map(([attribute, minLevel]) => ({ attribute, minLevel })),
    });
    itemId.set(it.key, created.itemId);
    if (it.labels) await c.put(`/api/items/${created.itemId}/labels`, { labels: it.labels });
    // 开工门:To Do → 非 To Do 前必须先有负责人
    if (it.assigned) await c.put(`/api/items/${created.itemId}/assignee`, { assigneeItemId: self.memberId });
    // 先建在 To Do 再迁到目标态:直建目标态不产 status_changed 活动,站会/燃尽/甘特时间锚全丢
    await c.patch(`/api/items/${created.itemId}`, {
      ...(it.status === "To Do" ? {} : { statusItemId: statusId.get(it.status) }),
      startDate: day(today, it.start),
      dueDate: day(today, it.due),
    });
  }
  log(`item 就绪:${ITEMS.length} 个(epic + 3 子项 + 4 独立)`);

  for (const s of SPRINTS) {
    for (const key of s.members) {
      await c.put(`/api/items/${itemId.get(key)}/group-membership`, {
        groupId: sprintId.get(s.n),
        groupType: "sprint",
      });
    }
  }
  // 必须在 item 全部开工之后再激活:To Do → 进行态会自动拉进 active sprint(YPJ-120),
  // 先激活会把 backlog 里的 epic / 性能压测一起吸进迭代 1(实测 added_reason=reopen)。
  await c.post(`/api/projects/${PROJECT_KEY}/groups/${sprintId.get(1)}/actions/start`, {});

  const milestone = await c.post(`/api/projects/${PROJECT_KEY}/milestones`, {
    name: "MVP 验收",
    targetDate: day(today, 3),
    description: "演示用验收口径:支付联调 + 报表导出可用即可交付",
  });
  await c.put(`/api/projects/${PROJECT_KEY}/milestones/${milestone.milestoneId}/items`, {
    itemIds: [itemId.get("pay"), itemId.get("report")],
  });
  await c.patch(`/api/projects/${PROJECT_KEY}/milestones/${milestone.milestoneId}`, { status: "in_progress" });

  const release = await c.post(`/api/projects/${PROJECT_KEY}/releases`, {
    name: "R1.0",
    targetDate: day(today, 10),
  });
  for (const key of ["order", "pay", "report"]) {
    await c.put(`/api/items/${itemId.get(key)}/release-membership`, { releaseId: release.releaseId });
  }
  log("里程碑「MVP 验收」+ 发布「R1.0」就绪");

  for (const [key, rows] of Object.entries(TIME_ENTRIES)) {
    for (const [offset, from, to, note] of rows) {
      await c.post(`/api/items/${itemId.get(key)}/time-entries`, {
        minutes: null,
        startedAt: localStamp(today, offset, from),
        endedAt: localStamp(today, offset, to),
        note,
      });
    }
  }
  log("工时补录就绪(跨天)");

  await c.post(`/api/items/${itemId.get("pay")}/dependencies`, { dependsOnItemId: itemId.get("order") });
  const checklist = [
    { text: "联调支付网关", done: false },
    { text: "回归下单主路径", done: true },
  ];
  for (const cl of checklist) {
    const row = await c.post(`/api/items/${itemId.get("order")}/checklist`, { text: cl.text });
    if (cl.done) await c.patch(`/api/checklist/${row.checklistItemId}`, { done: true });
  }
  await c.post(`/api/items/${itemId.get("order")}/comments`, { body: "下单主路径已跑通,支付网关等沙箱账号。" });
  await c.post(`/api/items/${itemId.get("order")}/comments`, { body: "库存扣减的并发场景今天补一版。" });
  await c.post(`/api/items/${itemId.get("pay")}/comments`, { body: "回调验签换成官方 SDK 了,待压测。" });
  log("依赖 / 清单(1 完成 1 未完)/ 评论就绪");

  // 站会「昨日完成」按自然日筛活动,活动时间只能由 SQL 回拨(dev only)
  backdateDoneActivity(itemId.get("report"), `${day(today, -1)} 10:20:00+08`);
  log("站会「昨日完成」锚点已回拨到昨天");

  await c.del(`/api/items/${itemId.get("draft")}`);
  log("回收站:1 条(待删草稿)");

  return { project, itemId, sprintId };
}

export function parseArgs(argv) {
  const opts = { server: "http://localhost:8081", token: null, today: new Date() };
  for (let i = 2; i < argv.length; i++) {
    const a = argv[i];
    if (a === "--server") opts.server = argv[++i];
    else if (a === "--token") opts.token = argv[++i];
    else if (a === "--today") {
      const [y, m, d] = argv[++i].split("-").map(Number);
      opts.today = new Date(y, m - 1, d);
    } else throw new Error(`未知参数:${a}`);
  }
  return opts;
}

async function main(argv) {
  const opts = parseArgs(argv);
  try {
    assertDevTarget(opts.server);
  } catch (e) {
    console.error(e.message);
    return 1;
  }
  const token = opts.token ?? session(join(homedir(), ".yangzhou", "sessions", "localhost-8081.json")).token;
  console.log(`ACME 演示数据 → ${opts.server}(今天 = ${day(opts.today)})`);
  try {
    const { itemId } = await seed({ server: opts.server, token, today: opts.today });
    console.log(`完成:${PROJECT_KEY} 共 ${itemId.size} 个 item。dev(3001)打开 ${PROJECT_KEY} 复核。`);
    return 0;
  } catch (e) {
    console.error(`失败:${e.message}`);
    return 1;
  }
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  main(process.argv).then((code) => {
    process.exitCode = code;
  });
}