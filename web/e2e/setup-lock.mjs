// globalSetup 并发锁(spec 0235):同机双套件起跑,第二条显式报错而非静默互踩清库。
// 锁放 os.tmpdir:被抢资源 = 本机 test 容器(docker + yangzhou_test),跨 worktree 全局。
// CI 不走这条路径(global-setup 先短路;service 库每 run 全新,无互踩)。
import {
  closeSync,
  existsSync,
  openSync,
  readFileSync,
  unlinkSync,
  writeSync,
} from "node:fs";
import os from "node:os";
import { join } from "node:path";

export const lockFile = () => join(os.tmpdir(), "yangzhou-e2e-setup.lock");

/** pid 探活;EPERM = 存在但无权限,视为活。 */
export function pidAlive(pid) {
  try {
    process.kill(pid, 0);
    return true;
  } catch (e) {
    return e.code === "EPERM";
  }
}

/** 独占建锁;已有活锁 → 显式报错(含人工出路);死锁(残留)→ 抢占。 */
export function acquire() {
  const file = lockFile();
  const payload = JSON.stringify({
    pid: process.pid,
    at: new Date().toISOString(),
  });
  try {
    const fd = openSync(file, "wx");
    writeSync(fd, payload);
    closeSync(fd);
    return file;
  } catch (e) {
    if (e.code !== "EEXIST") throw e;
    let pid = 0;
    try {
      pid = JSON.parse(readFileSync(file, "utf8")).pid;
    } catch {
      /* 空文件/半写 → 当死锁抢占 */
    }
    if (pid && pid !== process.pid && pidAlive(pid)) {
      throw new Error(
        `另一个占用 8082 test 容器的套件(e2e 全量 / api.http)正在跑(pid ${pid}),清库与 CLI 登录会互踩——等它结束再跑。` +
          `若确认没有套件在跑,删除锁文件后重试:${file}`,
      );
    }
    const fd = openSync(file, "w");
    writeSync(fd, payload);
    closeSync(fd);
    return file;
  }
}

/** 释放:只删自己持有的(或持有进程已死的残留);别人正持有则警告保留。 */
export function release() {
  const file = lockFile();
  if (!existsSync(file)) return;
  let pid = 0;
  try {
    pid = JSON.parse(readFileSync(file, "utf8")).pid;
  } catch {
    unlinkSync(file); // 损坏残留 → 删
    return;
  }
  if (pid === process.pid || !pidAlive(pid)) {
    unlinkSync(file);
  } else {
    console.warn(`setup-lock:锁被 pid ${pid} 持有,不释放(${file})`);
  }
}
