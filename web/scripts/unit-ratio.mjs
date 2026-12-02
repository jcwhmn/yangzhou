// 单测:e2e 比例门禁(spec 0214 / YPJ-339)。
// 分子 = 后端 gradle `test` 源集 XML 的 <testcase> 数(integrationTest 路径不同,天然不计入)
//      + 前端 vitest 报告的 numTotalTests(集成测试不计入分子)。
// 分母 = web/e2e/*.spec.ts 的静态 test() 计数(describe/skip/only 不算)。
// 用法:node web/scripts/unit-ratio.mjs [--backend <dir>] [--web <vitest.json>] [--e2e <dir>] [--min <n>]
// 阈值改点:CI = .github/workflows/unit.yml 的 --min;本地 = --min(缺省 8)。
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const webRoot = join(dirname(fileURLToPath(import.meta.url)), "..");
const repoRoot = join(webRoot, "..");

const usage =
  "用法:node web/scripts/unit-ratio.mjs [--backend <dir>] [--web <vitest.json>] [--e2e <dir>] [--min <n>]";

function walk(dir) {
  return readdirSync(dir).flatMap((name) => {
    const p = join(dir, name);
    return statSync(p).isDirectory() ? walk(p) : [p];
  });
}

// 后端:<dir>/<module>/build/test-results/test/*.xml,按模块归并
export function countBackend(dir) {
  const byModule = {};
  for (const file of walk(dir)) {
    const rel = relative(dir, file).split(/[\\/]/).join("/");
    if (!rel.includes("/build/test-results/test/") || !rel.endsWith(".xml"))
      continue;
    const module = rel.split("/")[0];
    const n = (readFileSync(file, "utf8").match(/<testcase /g) || []).length;
    byModule[module] = (byModule[module] || 0) + n;
  }
  return byModule;
}

export function countVitest(file) {
  if (!existsSync(file))
    throw new Error(`找不到 vitest JSON 报告:${file}(先跑 npm test)`);
  const n = JSON.parse(readFileSync(file, "utf8")).numTotalTests;
  if (typeof n !== "number")
    throw new Error(`vitest 报告缺 numTotalTests:${file}`);
  return n;
}

// shortcut: 静态计数;若将来在 describe 内用循环批量生成 test(),会少计 → 比例偏宽松(只会更易过)。
// 需要严格值时改跑 `npx playwright test --list`(不需浏览器/不起服务)。
export function countE2e(dir) {
  return readdirSync(dir)
    .filter((f) => f.endsWith(".spec.ts"))
    .reduce((sum, f) => {
      const text = readFileSync(join(dir, f), "utf8");
      return sum + (text.match(/(?<![\w.$])test\(/g) || []).length;
    }, 0);
}

export function evaluate(numerator, denominator, min) {
  if (!denominator) throw new Error("e2e 用例数为 0:检查 --e2e 目录");
  const need = Math.ceil(min * denominator);
  return { need, ratio: numerator / denominator, ok: numerator >= need };
}

function parseArgs(argv) {
  const opts = {
    backend: join(repoRoot, "backend"),
    web: join(webRoot, "coverage", "vitest-report.json"),
    e2e: join(webRoot, "e2e"),
    min: 8,
  };
  for (let i = 0; i < argv.length; i++) {
    const key = argv[i].replace(/^--/, "");
    const value = argv[++i];
    if (!(key in opts)) throw new Error(`未知参数:${argv[i - 1]}(见 --help)`);
    if (value === undefined) throw new Error(`缺参数值:--${key}`);
    opts[key] = value;
  }
  opts.min = Number(opts.min);
  if (Number.isNaN(opts.min)) throw new Error("--min 需为数字");
  return opts;
}

function main(argv) {
  if (argv.includes("-h") || argv.includes("--help")) {
    console.log(usage);
    return 0;
  }
  const opts = parseArgs(argv);
  const byModule = countBackend(opts.backend);
  const backendTotal = Object.values(byModule).reduce((a, b) => a + b, 0);
  const webTotal = countVitest(opts.web);
  const numerator = backendTotal + webTotal;
  const denominator = countE2e(opts.e2e);
  const { need, ratio, ok } = evaluate(numerator, denominator, opts.min);

  const modules = Object.entries(byModule)
    .map(([m, n]) => `${m}=${n}`)
    .join(" ");
  console.log(`后端单测 XML    ${modules} → ${backendTotal}`);
  console.log(`前端 vitest     → ${webTotal}`);
  console.log(`分子            → ${numerator}`);
  console.log(`分母 e2e test() → ${denominator}`);
  console.log(
    `比例 ${numerator}/${denominator} = ${ratio.toFixed(2)} ${ok ? "≥" : "<"} ${opts.min.toFixed(1)} ${ok ? "PASS" : `FAIL(需 ≥${need})`}`,
  );
  return ok ? 0 : 1;
}

if (
  process.argv[1] &&
  resolve(process.argv[1]) === fileURLToPath(import.meta.url)
) {
  try {
    process.exitCode = main(process.argv.slice(2));
  } catch (e) {
    console.error(`错误:${e.message}`);
    process.exitCode = 2;
  }
}
