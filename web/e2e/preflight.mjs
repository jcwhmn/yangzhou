// 单点登录前置探测(spec 0243):e2e 全 worker 共用一个 CLI token 槽,后端若开着单点校验,
// 任何一次重登都会踢掉已注入的会话 → 随机跳 /login。漏配 env 时没有提示,故 globalSetup 显式探测。
// 探测 = 同账号连登两次,拿第一次 token 请求 /api/members/me:200=单点已关;401=未关,立即 fail-fast。
export async function assertSingleSessionDisabled({
  api = process.env.E2E_API_URL ?? "http://127.0.0.1:8082",
  username = process.env.E2E_USERNAME ?? "me",
  password = process.env.E2E_PASSWORD ?? "secret123",
} = {}) {
  const login = async () => {
    const res = await fetch(`${api}/api/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password, clientType: "cli" }),
    }).catch(() => null);
    if (!res) throw new Error(`单点前置探测:连不到后端 ${api}`);
    if (!res.ok) {
      throw new Error(
        `单点前置探测:登录失败 ${res.status}(账号 ${username} 是否存在?先 POST /api/auth/bootstrap)`,
      );
    }
    return (await res.json()).token;
  };

  const first = await login();
  await login(); // 第二次登录:单点开启时会让第一个 token 失效
  const me = await fetch(`${api}/api/members/me`, {
    headers: { Authorization: `Bearer ${first}` },
  }).catch(() => null);
  if (!me) throw new Error(`单点前置探测:连不到后端 ${api}`);
  if (me.status === 401) {
    throw new Error(
      "后端单点登录未关闭,e2e 不可跑:第二次登录后第一个 token 已 401。" +
        " 8082 test 容器需 YANGZHOU_AUTH_SINGLE_SESSION_ENABLED=false(spec 0240/0243);" +
        "单点契约由 integrationTest 守,不靠 e2e。",
    );
  }
  if (!me.ok) {
    throw new Error(`单点前置探测:GET /api/members/me = ${me.status}`);
  }
  console.log(`单点前置探测通过:${api} 已关闭单点登录`);
}
