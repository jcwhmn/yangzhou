// Playwright globalSetup:跑前自动清测试库(spec 0021)。
// CI 短路:service 库每次全新。
// As-built(v3 方案):前端跑 prod server(next build && next start),无 HMR/按需编译,
// Fast Refresh 广播类 flake 物理根除——预热机制(warmup.mjs / pid 收尾)已随 dev 模式删除。
// 实测顺序:webServer 先起、globalSetup 后跑;globalSetup 不再接触前端服务,顺序无关紧要。
// spec 0243:前置探测 + 实例化 token 文件(写文件在 reset-db.mjs)
import { assertSingleSessionDisabled } from "./preflight.mjs";
import { ensureBootstrapUser, primeApiToken, resetDb } from "./reset-db.mjs";
import { acquire, release } from "./setup-lock.mjs";

export default async function globalSetup() {
  if (process.env.CI) {
    console.log("CI:globalSetup 短路(service 库全新)");
    await assertSingleSessionDisabled(); // spec 0243:先探测再写共享 token
    await primeApiToken(); // spec 0240:单点登录下全 worker 共享同一 token
    return; // 勿 process.exit:会连整个测试运行一起退出
  }
  // spec 0235:本地双套件并发起跑 → 第二条显式报错(清库互踩防护);CI 已短路,不走锁
  acquire();
  try {
    resetDb();
    await ensureBootstrapUser();
    await assertSingleSessionDisabled(); // spec 0243:探测放在 bootstrap 之后
    await primeApiToken(); // spec 0240:单点登录下全 worker 共享同一 token
  } catch (e) {
    release();
    throw e;
  }
}
