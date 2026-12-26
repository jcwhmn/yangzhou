// 探针(spec 0235):真实 globalSetup 连跑两条,第二条必须显式红(清库互踩防护)。
// 前提:test 容器在跑(D:/code/mianyang/flow-engine/script/app-infra.ps1 up test);清库只打 yangzhou_test,测试纪律允许。
// 用法:node web/e2e/lock-probe.mjs(探针自清理锁)
import { execFileSync } from "node:child_process";
import { unlinkSync } from "node:fs";

const setupUrl = JSON.stringify(
  new URL("./global-setup.mjs", import.meta.url).href,
);
const { lockFile, acquire, release } = await import(
  new URL("./setup-lock.mjs", import.meta.url).href
);

const run = () =>
  execFileSync(
    process.execPath,
    ["-e", `import g from ${setupUrl}; g().then(() => console.log("OK"))`],
    { encoding: "utf8", timeout: 90_000 },
  );

try {
  unlinkSync(lockFile()); // 清残留(死 pid 锁本可抢占,显式清更直白)
} catch {}

// 第一条:应跑通(锁 → 清库 → bootstrap;进程退出留死 pid 锁)
run();
console.log("第一条 globalSetup OK");

// 模拟并发:本进程持锁(活 pid),第二条必须显式红
acquire();
let ok;
try {
  run();
  console.log("探针失败:第二条跑成了(锁没拦住)");
  process.exitCode = 1;
} catch (e) {
  const msg = String(e.stderr || "");
  ok = msg.includes("另一个占用 8082 test 容器的套件");
  console.log(
    ok
      ? "探针通过:第二条显式红,文案含锁指引"
      : "探针失败,输出:\n" + msg.slice(0, 600),
  );
  if (!ok) process.exitCode = 1;
} finally {
  release();
}
