import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";

/**
 * YPJ-579(spec 0216 返工第 2 轮):常驻导航(侧栏/顶栏/面包屑)每个 `next/link` 必须 `prefetch={false}`。
 *
 * 为什么静态扫:这些链接装在整页 layout / 顶栏里,渲染一条就等于给「每个页面」加 13+ 条 `?_rsc` 预取
 * (2026-12-19 用户手测实锤)。挂载整页 layout 的组件测试代价远大于收益,故用源码不变式守住。
 * 加新导航链接时:漏写 `prefetch={false}` → 本测试红。
 */
const FILES = [
  "app/p/[key]/layout.tsx",
  "components/AppNav.tsx",
  "components/ProjectBreadcrumbs.tsx",
  "components/ProjectToolbar.tsx",
];

/** 取出每处 Link 的标签文本(从 `component={Link}` / `<Link` 到下一个 `>` 前) */
function linkTags(src: string): string[] {
  const tags: string[] = [];
  const re = /component=\{Link\}|<Link\b/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(src)) !== null) {
    const end = src.indexOf(">", m.index);
    tags.push(src.slice(m.index, end === -1 ? src.length : end));
  }
  return tags;
}

describe("常驻导航链接不预取(YPJ-579)", () => {
  for (const file of FILES) {
    it(`${file}:每个 next/link 都带 prefetch={false}`, () => {
      const src = readFileSync(path.resolve(__dirname, "..", file), "utf8");
      const tags = linkTags(src);
      expect(tags.length).toBeGreaterThan(0); // 扫不到 = 正则失效,同样要红
      const bad = tags.filter((t) => !t.includes("prefetch={false}"));
      expect(bad).toEqual([]);
    });
  }
});
