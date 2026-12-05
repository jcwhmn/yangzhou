// 共享 API token 文件路径(spec 0243):按 API 实例(host:port)命名,同机多实例不串 token。
// helpers.ts 里有同一公式的 TS 版(allowJs=false,不能直接 import .mjs);改一处必须同步另一处。
import os from "node:os";
import path from "node:path";

export function apiTokenFile(apiURL) {
  const { host } = new URL(apiURL);
  return path.join(
    os.tmpdir(),
    `yangzhou-e2e-api-token-${host.replace(/[^a-zA-Z0-9.-]+/g, "-")}.json`,
  );
}

export const API_TOKEN_FILE = apiTokenFile(
  process.env.E2E_API_URL ?? "http://127.0.0.1:8082",
);
