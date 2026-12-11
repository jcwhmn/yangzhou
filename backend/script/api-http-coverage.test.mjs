// api-http-coverage.mjs 单测(YPJ-432/spec 0283):归一化与差集,fixtures 全内联
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  coverageOf,
  normalizePath,
  openapiOperations,
} from "./api-http-coverage.mjs";

test("normalizePath:{{host}} 前缀、query、绝对 URL、{{var}} 通配", () => {
  assert.equal(
    normalizePath("{{host}}/api/projects/{{pkey}}/gantt?scope=all"),
    "/api/projects/*/gantt",
  );
  assert.equal(
    normalizePath("http://localhost:8082/api/auth/login"),
    "/api/auth/login",
  );
  assert.equal(normalizePath("{{host}}/api/items/{{itemId}}"), "/api/items/*");
  assert.equal(normalizePath("/health"), null);
});

test("normalizePath:OpenAPI {var} 段同样通配", () => {
  assert.equal(
    normalizePath("/api/projects/{key}/items/{itemId}"),
    "/api/projects/*/items/*",
  );
});

test("openapiOperations:仅写方法,tag/operationId 提取", () => {
  const doc = {
    paths: {
      "/api/x": {
        get: { operationId: "getX", tags: ["x-controller"] },
        head: { operationId: "h" },
      },
    },
  };
  const ops = openapiOperations(doc);
  assert.deepEqual(ops, [
    { method: "GET", path: "/api/x", tag: "x-controller", operationId: "getX" },
  ]);
});

test("coverageOf:变量段通配匹配、段数不误配、query 忽略、非 /api 忽略", () => {
  const http = [
    "### A",
    "GET {{host}}/api/projects/{{pkey}}/items/{{itemId}}",
    "",
    "### B",
    "GET {{host}}/api/health?x=1",
  ].join("\n");
  const doc = {
    paths: {
      "/api/projects/{key}/items/{itemId}": {
        get: { operationId: "a", tags: ["t"] },
      },
      "/api/projects/{key}/items": { get: { operationId: "b", tags: ["t"] } },
      "/api/health": { get: { operationId: "c", tags: ["t"] } },
      "/actuator/health": { get: { operationId: "d", tags: ["t"] } },
    },
  };
  const { total, covered, missing } = coverageOf(http, doc);
  assert.equal(total, 3); // /actuator 忽略
  assert.equal(covered, 2); // 变量段通配命中 + health(query 忽略)
  assert.deepEqual(
    missing.map((m) => `${m.method} ${m.path}`),
    ["GET /api/projects/{key}/items"], // 段数不同不误配;path 保留原始模板(显示用)
  );
});

test("coverageOf:方法不同不算覆盖", () => {
  const http = ["### A", "POST {{host}}/api/auth/login"].join("\n");
  const doc = {
    paths: {
      "/api/auth/login": { delete: { operationId: "del", tags: ["t"] } },
    },
  };
  const { total, covered } = coverageOf(http, doc);
  assert.equal(total, 1);
  assert.equal(covered, 0);
});
