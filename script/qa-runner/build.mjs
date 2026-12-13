// YPJ-481(spec 0292 §5 C / §6):重建 test 容器 + 健康探针 + 端口预检。
// 容器重建**只走** script/app-infra.ps1(内含 bootJar + 复制 backend/app.jar + compose build,契约单点)。
import net from "node:net";
import path from "node:path";
import { run } from "./proc.mjs";

const tail = (s, n = 40) => s.trim().split(/\r?\n/).slice(-n).join("\n");

function ps(scriptPath, args, { cwd, timeoutMs }) {
  return run(
    "powershell.exe",
    ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", scriptPath, ...args],
    { cwd, timeoutMs },
  );
}

/** C2/C4/C5:先 build(bootJar + 镜像)再 up(bootRun 起容器);失败按「构建/环境」分。 */
export async function rebuildTest({ repoRoot, timeouts, log = () => {} }) {
  const script = path.join(repoRoot, "script", "app-infra.ps1");
  log("app-infra build test(含 bootJar + 镜像)…");
  const build = await ps(script, ["build", "test"], { cwd: repoRoot, timeoutMs: timeouts.compose });
  if (build.code !== 0) {
    // bootJar 失败 = 编译错(构建故障);docker 失败 = 环境故障。以输出关键词区分。
    const isCompile = /bootJar 失败|compileKotlin|error:|error\(/.test(build.stdout + build.stderr);
    return {
      ok: false,
      faultClass: isCompile ? "build" : "env",
      detail: tail(build.stderr || build.stdout),
    };
  }
  log("app-infra up test…");
  const up = await ps(script, ["up", "test"], { cwd: repoRoot, timeoutMs: timeouts.compose });
  if (up.code !== 0) return { ok: false, faultClass: "env", detail: tail(up.stderr || up.stdout) };
  const healthy = await waitHealthy(timeouts.health);
  if (!healthy) return { ok: false, faultClass: "env", detail: "8082 在超时内无 HTTP 响应" };
  return { ok: true };
}

/** C5:拿到任意 HTTP 响应即算起(401 未认证属正常,说明应用在跑)。 */
export async function waitHealthy(timeoutMs, url = "http://127.0.0.1:8082/actuator/health") {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      await fetch(url, { signal: AbortSignal.timeout(5_000) });
      return true;
    } catch {
      await new Promise((r) => setTimeout(r, 3_000));
    }
  }
  return false;
}

/** C6/C7:端口被占(含「非容器进程」语义由调用方结合上下文判断)。 */
export function portBusy(port) {
  return new Promise((resolve) => {
    const sock = net.connect({ host: "127.0.0.1", port }, () => {
      sock.destroy();
      resolve(true);
    });
    sock.on("error", () => resolve(false));
    sock.setTimeout(2_000, () => {
      sock.destroy();
      resolve(false);
    });
  });
}