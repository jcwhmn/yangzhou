import { readdirSync, readFileSync, statSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";

/**
 * YPJ-579(spec 0216 返工第 3 轮):**全仓**每个 `next/link` 标签都必须 `prefetch={false}`。
 *
 * 为什么静态扫:next/link 不把 `prefetch` 渲进 DOM(实测 `<a href>`),渲染断言抓不到;
 * 而一条列表行链接就是每条 1 个 `?_rsc` 预取(2026-12-19 三轮手测实锤)。
 *
 * 为什么从「4 个常驻导航文件」扩成全仓:前两轮按文件手列名单,没列到的页面(详情/日历/甘特/
 * 概览/工时/首页)就漏,手测一轮补一处。这里改成自动发现:凡 import 了 `next/link` 的文件都扫。
 * 加新链接漏写 `prefetch={false}` → 本测试红;真要预取(罕见)就加进 ALLOW 并写明理由。
 */

/** 根:web/。__dirname = web/components。 */
const WEB_ROOT = path.resolve(__dirname, "..");

/** 显式放行的预取(当前为空:全仓口径就是「不预取」)。格式:`相对 web/ 的路径`。 */
const ALLOW: string[] = [];

/** 不算「页面链接」的目录(依赖、构建产物、覆盖报告)。 */
const SKIP_DIRS = new Set(["node_modules", ".next", "coverage", "public"]);

const SCAN_EXTS = new Set([".ts", ".tsx"]);

function walk(dir: string, out: string[] = []): string[] {
  for (const entry of readdirSync(dir)) {
    const full = path.join(dir, entry);
    const st = statSync(full);
    if (st.isDirectory()) {
      if (SKIP_DIRS.has(entry)) continue;
      walk(full, out);
    } else if (SCAN_EXTS.has(path.extname(entry))) {
      out.push(full);
    }
  }
  return out;
}

/** 取出每处 Link 的标签文本(标签起始到该标签结束的 `>`)。
 *  2026-12-19 返工第 4 轮:原正则只有 `component={Link}` / `<Link`,漏了 MUI 的
 *  `CardActionArea LinkComponent={Link}`(首页项目卡),于是第四轮手测才抓到。这里改成
 *  「**Link 作为 JSX 属性值**的所有形」:任何 `={…Link}`(`component` / `LinkComponent` /
 *  `as` / 别名 `NextLink` 都算)与 `<Link`。新增第三种写法(slots 里的 `root: Link` 等)
 *  须同步扩这里,否则守卫静默放过。 */
function linkTags(src: string): string[] {
  const tags: string[] = [];
  const re = /<Link\b|=\s*\{\s*[A-Za-z0-9_$]*Link\s*\}/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(src)) !== null) {
    const end = src.indexOf(">", m.index);
    tags.push(src.slice(m.index, end === -1 ? src.length : end));
  }
  return tags;
}

const rel = (p: string) => path.relative(WEB_ROOT, p).replaceAll("\\", "/");

/** 只有真的 import 了 next/link 的文件,`<Link>` 才是 next/link(MUI 的 Link 是裸 `<a>`,无预取)。 */
const importsNextLink = (src: string) => /from\s+["']next\/link["']/.test(src);

describe("全仓 next/link 不预取(YPJ-579)", () => {
  const files = walk(WEB_ROOT).filter((f) =>
    importsNextLink(readFileSync(f, "utf8")),
  );

  it("扫到 next/link 文件(正则/遍历失效时同样要红)", () => {
    expect(files.length).toBeGreaterThan(10);
  });

  it(`每个 next/link 标签都带 prefetch={false}(${ALLOW.length} 处显式放行)`, () => {
    const bad = files
      .filter((f) => !ALLOW.includes(rel(f)))
      .flatMap((f) =>
        linkTags(readFileSync(f, "utf8"))
          .filter((t) => !t.includes("prefetch={false}"))
          .map((t) => `${rel(f)}: ${t.split("\n")[0]}`),
      );
    expect(bad).toEqual([]);
  });
});
