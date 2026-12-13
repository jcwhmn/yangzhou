// YPJ-481(spec 0292 §6):子进程执行 + 超时杀进程树(Windows 用 taskkill /T /PID,禁 /IM)。
import { spawn } from "node:child_process";

/**
 * @returns {Promise<{code:number|null, stdout:string, stderr:string, timedOut:boolean}>}
 */
export function run(cmd, args, { cwd, timeoutMs, env, shell = false, onLine } = {}) {
  return new Promise((resolve) => {
    const child = spawn(cmd, args, {
      cwd,
      shell,
      env: { ...process.env, ...env },
      windowsHide: true,
    });
    let stdout = "";
    let stderr = "";
    let timedOut = false;
    let buf = "";
    const timer =
      timeoutMs &&
      setTimeout(() => {
        timedOut = true;
        killTree(child.pid);
      }, timeoutMs);
    child.stdout.on("data", (d) => {
      const s = d.toString();
      stdout += s;
      if (onLine) {
        buf += s;
        const parts = buf.split("\n");
        buf = parts.pop();
        for (const line of parts) onLine(line);
      }
    });
    child.stderr.on("data", (d) => (stderr += d.toString()));
    child.on("error", (e) => {
      if (timer) clearTimeout(timer);
      resolve({ code: -1, stdout, stderr: stderr + String(e.message), timedOut });
    });
    // 用 exit 而非 close:docker/powershell 可能把管道留给孙进程,
    // close 会一直等 stdio 关闭 → 整轮假卡死(冒烟实锤)。
    child.on("exit", (code) => {
      if (timer) clearTimeout(timer);
      if (onLine && buf) onLine(buf);
      resolve({ code, stdout, stderr, timedOut });
    });
  });
}

export function killTree(pid) {
  if (!pid) return;
  spawn("taskkill", ["/T", "/F", "/PID", String(pid)], { windowsHide: true }).on("error", () => {});
}
