// YPJ-548(spec 0319):控制台写永不阻塞主循环。
// Windows QuickEdit 选中即暂停读 stdout → write 返回 false → 丢弃控制台行(不等待 drain);
// drain 后恢复。run.log 由调用方**先**落盘,不受影响。
import { appendFileSync } from "node:fs";
import path from "node:path";

export function consoleWriter(stream) {
  let blocked = false;
  stream.on("drain", () => {
    blocked = false;
  });
  // 控制台关闭/管道断裂:静默降级为只写 run.log,不抛
  stream.on("error", () => {
    blocked = true;
  });
  return (line) => {
    if (blocked) return;
    if (!stream.write(line)) blocked = true;
  };
}

/** run.log 追加:格式固定 `UTC ISO 空格 msg\n`(spec 0314 起机器比对依赖,勿改)。 */
export function fileAppender(file) {
  return (msg) => appendFileSync(file, `${new Date().toISOString()} ${msg}\n`);
}

/** 票级日志:先落 run.log(权威证据),再写控制台(可丢)。 */
export function makeLogger({ runDir, qlog }) {
  const toFile = fileAppender(path.join(runDir, "run.log"));
  return (msg) => {
    toFile(msg);
    qlog(msg);
  };
}