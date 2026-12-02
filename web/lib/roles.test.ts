import { describe, expect, it } from "vitest";

import { Role } from "./roles";

describe("Role", () => {
  it("wire 值与后端 persistence Role 枚举一致", () => {
    expect(Role).toEqual({ admin: "admin", lead: "lead", member: "member" });
  });
});
