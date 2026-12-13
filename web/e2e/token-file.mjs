// 共享 API token 文件路径(spec 0243):按 API 实例(host:port)命名,同机多实例不串 token。
// YPJ-476:键归一——localhost 与 127.0.0.1 是同一后端,塌成同一文件;
// 曾因 config.ts 用 localhost、这里用 127.0.0.1,globalSetup 写 A、helpers 读 B,复用死 token 全 401。
// helpers.ts 里有同一公式的 TS 版(allowJs=false,不能直接 import .mjs);改一处必须同步另一处。
import os from "node:os";
import path from "node:path";

/** host 键归一:strip 端口前先统一 localhost → 127.0.0.1(同一回环,同一 token 域)。 */
function tokenKey(apiURL) {
  const url = new URL(apiURL);
  const host = url.hostname === "localhost" ? "127.0.0.1" : url.hostname;
  return `${host}:${url.port}`;
}

export function apiTokenFile(apiURL) {
  return path.join(
    os.tmpdir(),
    `yangzhou-e2e-api-token-${tokenKey(apiURL).replace(/[^a-zA-Z0-9.-]+/g, "-")}.json`,
  );
}

export const API_TOKEN_FILE = apiTokenFile(
  process.env.E2E_API_URL ?? "http://127.0.0.1:8082",
);
