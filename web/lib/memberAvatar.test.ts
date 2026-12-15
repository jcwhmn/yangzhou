import { describe, expect, it } from "vitest";

import { tokens } from "./tokens";
import { memberColor, memberInitials } from "./memberAvatar";

/** spec 0305(YPJ-519):首字母/派生色纯函数——卡面头像的确定性真相源。 */
describe("memberInitials", () => {
  it("MA1:中文名取首字符", () => {
    expect(memberInitials("张三")).toBe("张");
    expect(memberInitials("产品负责人·Yang")).toBe("产");
    expect(memberInitials("老二")).toBe("老");
  });

  it("MA2:纯 ASCII 取首末词首字母,大写", () => {
    expect(memberInitials("QA·Chen")).toBe("QC");
    expect(memberInitials("qa chen")).toBe("QC");
    expect(memberInitials("DevOps-Wang")).toBe("DW");
    expect(memberInitials("me")).toBe("M");
  });

  it("MA3:空/空白返回空串", () => {
    expect(memberInitials(null)).toBe("");
    expect(memberInitials("   ")).toBe("");
  });
});

describe("memberColor", () => {
  it("MA4:同名恒定,且落调色板内", () => {
    const c = memberColor("老二");
    expect(c).toBe(memberColor("老二"));
    expect(tokens.memberPalette).toContain(c);
  });

  it("MA5:空名回中性色", () => {
    expect(memberColor(null)).toBe(tokens.neutral);
  });

  it("MA6:项目常见成员互相不同色(区别度兜底)", () => {
    const names = [
      "me",
      "老二",
      "老大",
      "QA·Chen",
      "QA Agent",
      "产品负责人·Yang",
      "前端开发·Li",
      "DevOps·Wang",
      "后端开发·Jcwhmn",
      "小李",
      "小王",
    ];
    const colors = names.map((n) => memberColor(n));
    // 16 色调色板下,11 个名字撞色的组合应极少;允许至多 2 处重复
    expect(new Set(colors).size).toBeGreaterThanOrEqual(names.length - 2);
  });
});
