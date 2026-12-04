// spec 0235:全量跑完释放 globalSetup 并发锁(自己持有或持有进程已死才删)。
import { release } from "./setup-lock.mjs";

export default async function globalTeardown() {
  if (process.env.CI) return; // globalSetup 短路,无锁可放
  release();
}
