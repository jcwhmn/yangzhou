// E2E 运行配置:.env 可覆盖(见 .env.example),未配置时回落本机默认值。
// YPJ-476:默认值三处归一(config.ts / token-file.mjs / reset-db.mjs)——
// 曾因 localhost vs 127.0.0.1 两套键写读不同 token 文件,API 预置复用死 token 全 401。
// 本地拓扑:8082=test 容器(8080=prod);3000=prod web 常驻,e2e 前端默认自建 3003 防复用 prod。
import fs from "node:fs";
import path from "node:path";

const envFile = path.join(__dirname, ".env");
if (fs.existsSync(envFile)) {
  for (const line of fs.readFileSync(envFile, "utf8").split("\n")) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$/);
    if (m && process.env[m[1]] === undefined) process.env[m[1]] = m[2];
  }
}

/** 本机默认拓扑(YPJ-118):3000+8080=prod(web 常驻)、3001+8081=dev、3003=自建 e2e 前端、8082=test。 */
const DEFAULT_FRONT = "http://127.0.0.1:3003";
const DEFAULT_API = "http://127.0.0.1:8082";

const baseURL = process.env.E2E_BASE_URL ?? DEFAULT_FRONT;

// prod 守卫(YPJ-476):3000 是 PM 真实数据的前端;reuseExistingServer 会静默复用它,
// UI 打 prod 库 → 登录 401 假象、甚至污染 PM 数据。显式指 3000 必须带 E2E_ALLOW_PROD=1 才放行。
if (
  !process.env.CI &&
  process.env.E2E_ALLOW_PROD !== "1" &&
  /\/\/(localhost|127\.0\.0\.1):3000(\/|$)/.test(baseURL)
) {
  throw new Error(
    [
      "E2E_BASE_URL 指向 3000(= prod web 常驻,真库 yangzhou)。",
      "reuseExistingServer 会复用它,UI 打 prod → 登录 401 假象/数据污染。",
      "正确跑法(web/ 目录):",
      "  E2E_FRONT_PORT=3003 E2E_BASE_URL=http://localhost:3003 npx playwright test",
      "确要打 prod:设 E2E_ALLOW_PROD=1(自担风险)。",
    ].join("\n"),
  );
}

export const config = {
  /** 前端 dev server(Playwright baseURL / webServer 探活);默认 3003,防复用 3000 prod 容器 */
  baseURL,
  /** 后端 API(用例的 API 预置/清理直连;页面请求走前端代理)。8082=test 容器(8080=prod) */
  apiURL: process.env.E2E_API_URL ?? DEFAULT_API,
  username: process.env.E2E_USERNAME ?? "me",
  password: process.env.E2E_PASSWORD ?? "secret123",
};
