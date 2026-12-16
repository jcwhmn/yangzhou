// YPJ-548(spec 0319):控制台写非阻塞(阻塞即丢弃)+ run.log 先落盘。
import assert from "node:assert/strict";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import { EventEmitter } from "node:events";
import { tmpdir } from "node:os";
import path from "node:path";
import test from "node:test";
import { consoleWriter, fileAppender, makeLogger } from "./log.mjs";

/** 假 stream:第一次 write 返回 false(模拟终端停读),记录每次写入。 */
function fakeStream(failFrom = Infinity) {
  const s = new EventEmitter();
  s.lines = [];
  s.write = (line) => {
    s.lines.push(line);
    return s.lines.length < failFrom;
  };
  return s;
}

test("L1:write 返回 false 后丢弃后续行(不等待 drain)", () => {
  const s = fakeStream(1);
  const w = consoleWriter(s);
  w("a");
  w("b");
  w("c");
  assert.deepEqual(s.lines, ["a"], "只写了触发阻塞的那一行,b/c 丢弃");
});

test("L2:drain 后恢复打印", () => {
  const s = fakeStream(1);
  const w = consoleWriter(s);
  w("a");
  w("b");
  s.emit("drain");
  w("c");
  assert.deepEqual(s.lines, ["a", "c"]);
});

test("L3:makeLogger 先落 run.log 再写控制台", () => {
  const runDir = mkdtempSync(path.join(tmpdir(), "qa-log-"));
  try {
    let seen = null;
    const log = makeLogger({ runDir, qlog: () => (seen = readFileSync(path.join(runDir, "run.log"), "utf8")) });
    log("hello");
    assert.match(seen, /hello\n$/, "写控制台时文件里已有该行");
  } finally {
    rmSync(runDir, { recursive: true, force: true });
  }
});

test("L4:run.log 行格式不变(UTC ISO + 空格 + 内容)", () => {
  const runDir = mkdtempSync(path.join(tmpdir(), "qa-log-"));
  try {
    const toFile = fileAppender(path.join(runDir, "run.log"));
    toFile("step ok");
    toFile("step2 ok");
    const lines = readFileSync(path.join(runDir, "run.log"), "utf8").split("\n");
    assert.equal(lines.length, 3, "两行 + 末尾空串");
    assert.match(lines[0], /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z step ok$/);
    assert.match(lines[1], /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z step2 ok$/);
  } finally {
    rmSync(runDir, { recursive: true, force: true });
  }
});