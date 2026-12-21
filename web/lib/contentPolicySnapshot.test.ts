import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

import snapshot from "./contentPolicy.snapshot.json";

/** YPJ-613(spec 0378 As-built 补丁):web 内快照 = 仓库根 content-policy.json 单源的镜像,漂移即红。 */
describe("contentPolicy.snapshot", () => {
  it("快照与仓库根 content-policy.json 一致(单源漂移守卫)", () => {
    const root = JSON.parse(
      readFileSync(resolve(__dirname, "../../content-policy.json"), "utf8"),
    );
    expect(snapshot).toEqual(root);
  });
});
