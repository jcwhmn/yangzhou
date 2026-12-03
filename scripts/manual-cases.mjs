#!/usr/bin/env node
// 手工用例:每票一文件 → 拼接总档(build.md)+ 单文件查看器(build.html)。两份产物均不入库(gitignore)。
// 用法:node scripts/manual-cases.mjs [--check]
import { readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
const DIR = join(ROOT, 'docs', 'testing', 'manual-cases');
const OUT_MD = join(ROOT, 'docs', 'testing', 'manual-cases.build.md');
const OUT_HTML = join(ROOT, 'docs', 'testing', 'manual-cases.build.html');

const TAG_RULES = [
  ['甘特', /甘特|gantt/i],
  ['看板', /看板|board/i],
  ['表格', /表格|table/i],
  ['详情页', /详情页|详情/],
  ['sprint', /sprint|迭代/i],
  ['e2e', /e2e|playwright/i],
  ['后端', /后端|gradle|spring|jacoco|flyway|覆盖率|迁移/i],
  ['前端', /前端|vitest|组件|mui|hook|tsc|\bweb\b/i],
  ['CLI', /\bcli\b|\byz\b/i],
];

const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

const inline = (s) =>
  esc(s)
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\[([^\]]+)\]\(([^)]+)\)/g, '<a href="$2">$1</a>');

/** 只渲染本仓库用例用到的 md 子集:标题/引用/列表(含勾选框)/表格/围栏代码/分隔线/段落。 */
export function mdToHtml(md) {
  const out = [];
  const lines = md.split('\n');
  let list = null; // 'ul' | 'ol'
  let quote = false;
  let fence = false;
  const closeList = () => {
    if (list) { out.push('</' + list + '>'); list = null; }
  };
  const closeQuote = () => {
    if (quote) { out.push('</blockquote>'); quote = false; }
  };
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const next = lines[i + 1] ?? '';
    if (line.startsWith('```')) {
      closeList(); closeQuote();
      out.push(fence ? '</code></pre>' : '<pre><code>');
      fence = !fence;
      continue;
    }
    if (fence) { out.push(esc(line)); continue; }
    const table = line.startsWith('|') && /^\|[\s:|-]+\|$/.test(next);
    if (table) {
      closeList(); closeQuote();
      const head = line.split('|').slice(1, -1).map((c) => `<th>${inline(c.trim())}</th>`).join('');
      out.push(`<table><thead><tr>${head}</tr></thead><tbody>`);
      let j = i + 2;
      for (; j < lines.length && lines[j].startsWith('|'); j++) {
        const row = lines[j].split('|').slice(1, -1).map((c) => `<td>${inline(c.trim())}</td>`).join('');
        out.push(`<tr>${row}</tr>`);
      }
      out.push('</tbody></table>');
      i = j - 1;
      continue;
    }
    const h = /^(#{1,6})\s+(.*)$/.exec(line);
    if (h) {
      closeList(); closeQuote();
      out.push(`<h${h[1].length}>${inline(h[2])}</h${h[1].length}>`);
      continue;
    }
    if (/^(---|\*\*\*)\s*$/.test(line)) {
      closeList(); closeQuote();
      out.push('<hr>');
      continue;
    }
    if (line.startsWith('>')) {
      closeList();
      if (!quote) { out.push('<blockquote>'); quote = true; }
      out.push(`<p>${inline(line.replace(/^>\s?/, ''))}</p>`);
      continue;
    }
    closeQuote();
    const task = /^([-*])\s+\[([ xX])\]\s+(.*)$/.exec(line);
    if (task) {
      if (list !== 'ul') { closeList(); out.push('<ul class="tasks">'); list = 'ul'; }
      out.push(`<li><input type="checkbox" disabled${task[2].toLowerCase() === 'x' ? ' checked' : ''}> ${inline(task[3])}</li>`);
      continue;
    }
    const ul = /^[-*]\s+(.*)$/.exec(line);
    const ol = /^\d+\.\s+(.*)$/.exec(line);
    if (ul || ol) {
      const want = ul ? 'ul' : 'ol';
      if (list !== want) { closeList(); out.push(`<${want}>`); list = want; }
      out.push(`<li>${inline((ul || ol)[1])}</li>`);
      continue;
    }
    if (line.trim() === '') { closeList(); continue; }
    closeList();
    out.push(`<p>${inline(line)}</p>`);
  }
  closeList(); closeQuote();
  return out.join('\n');
}

/** 解析一个用例文件:front matter(item/spec/date/tags)+ 标题 + 正文。 */
export function parseCase(file, raw) {
  const lines = raw.replace(/\r\n/g, '\n').split('\n');
  if (lines[0] !== '---') throw new Error(`${file}: 缺 front matter`);
  const end = lines.indexOf('---', 1);
  if (end < 0) throw new Error(`${file}: front matter 未闭合`);
  const meta = {};
  for (const l of lines.slice(1, end)) {
    const [k, ...rest] = l.split(':');
    meta[k.trim()] = rest.join(':').trim();
  }
  const body = lines.slice(end + 1);
  const titleIdx = body.findIndex((l) => l.startsWith('# '));
  if (titleIdx < 0) throw new Error(`${file}: 缺 # 标题`);
  const title = body[titleIdx].slice(2).trim();
  const text = body.slice(titleIdx + 1).join('\n').trim();
  const tags = meta.tags
    ? meta.tags.replace(/^\[|\]$/g, '').split(',').map((t) => t.trim()).filter(Boolean)
    : TAG_RULES.filter(([, re]) => re.test(title + ' ' + text)).map(([t]) => t).slice(0, 4);
  if (!meta.item) throw new Error(`${file}: front matter 缺 item`);
  return { item: meta.item, spec: meta.spec || '', date: meta.date || '', tags, title, text, file };
}

export function loadCases(dir = DIR) {
  const cases = readdirSync(dir)
    .filter((f) => f.endsWith('.md') && f !== 'README.md')
    .map((f) => parseCase(f, readFileSync(join(dir, f), 'utf8')));
  return cases.sort((a, b) => (a.date + a.item).localeCompare(b.date + b.item));
}

const heading = (c) =>
  `${c.item} ${c.title}${c.spec && !c.title.includes(`spec ${c.spec}`) ? ` (spec ${c.spec})` : ''}`;

export function renderMd(cases, readme) {
  const byTag = new Map();
  for (const c of cases) {
    for (const t of c.tags.length ? c.tags : ['未标']) {
      if (!byTag.has(t)) byTag.set(t, []);
      byTag.get(t).push(c);
    }
  }
  const toc = [...byTag.keys()].sort().map((t) => `- **${t}**(${byTag.get(t).length}):` +
    byTag.get(t).map((c) => `[${c.date} ${c.item}](#${c.item.toLowerCase()})`).join(' · ')).join('\n');
  const body = cases.map((c) => `\n---\n\n## ${heading(c)}\n\n${c.text}\n`).join('');
  return `${readme}\n\n---\n\n# 目录(按 tag)\n\n${toc}\n${body}`;
}

export function renderHtml(cases, readme) {
  const chips = [...new Set(cases.flatMap((c) => c.tags))].sort();
  const nav = cases.map((c) => `<li data-tags="${esc(c.tags.join(' '))}" data-key="${esc((c.item + ' ' + c.title + ' ' + c.tags.join(' ')).toLowerCase())}">` +
    `<a href="#${c.item}"><b>${c.item}</b> <span class="d">${c.date}</span><br>${esc(c.title)}</a></li>`).join('\n');
  const sections = cases.map((c) => `<section id="${c.item}" data-tags="${esc(c.tags.join(' '))}" data-key="${esc((c.item + ' ' + c.title + ' ' + c.tags.join(' ')).toLowerCase())}">` +
    `<h1>${esc(heading(c))}</h1><div class="tags">${c.tags.map((t) => `<span>${esc(t)}</span>`).join('')}</div>` +
    mdToHtml(c.text) + '</section>').join('\n');
  const chipHtml = chips.map((t) => `<button class="chip" data-tag="${esc(t)}">${esc(t)}</button>`).join(' ');
  return `<!doctype html>
<html lang="zh"><meta charset="utf-8"><title>手工测试用例(${cases.length} 票)</title>
<style>
 body{margin:0;font:15px/1.65 -apple-system,"Segoe UI","Microsoft YaHei",sans-serif;color:#1b1b1b}
 #nav{position:fixed;inset:0 auto 0 0;width:340px;overflow:auto;border-right:1px solid #dcdcdc;background:#fafafa;padding:12px}
 #nav h2{margin:0 0 8px;font-size:15px} #q{width:100%;box-sizing:border-box;padding:6px 8px;border:1px solid #c8c8c8;border-radius:6px}
 .chip{margin:6px 4px 0 0;padding:2px 9px;border:1px solid #c8c8c8;border-radius:12px;background:#fff;cursor:pointer;font-size:12px}
 .chip.on{background:#1b1b1b;color:#fff;border-color:#1b1b1b}
 #list{list-style:none;margin:10px 0 0;padding:0;font-size:13px} #list li{border-top:1px solid #ececec}
 #list a{display:block;padding:7px 2px;color:inherit;text-decoration:none} #list a:hover{background:#eee}
 #list .d{color:#888;font-size:12px}
 main{margin-left:340px;padding:4px 36px 60vh;max-width:980px}
 section{background:#fff;margin:0 0 4px} h1{font-size:21px;margin:26px 0 6px;padding-top:14px;border-top:1px solid #e6e6e6}
 .tags span{display:inline-block;font-size:12px;color:#555;background:#eee;border-radius:10px;padding:1px 8px;margin-right:5px}
 ul.tasks{list-style:none;padding-left:2px} ul.tasks li{margin:5px 0} input[type=checkbox]{margin-right:6px}
 code{background:#f2f2f2;padding:1px 4px;border-radius:3px;font-size:13px}
 table{border-collapse:collapse;margin:10px 0;font-size:13px} th,td{border:1px solid #dcdcdc;padding:4px 9px;text-align:left}
 blockquote{margin:8px 0;padding:2px 12px;border-left:3px solid #ccc;color:#444;background:#fbfbfb}
 pre{background:#f6f6f6;padding:10px;overflow:auto} hr{border:0;border-top:1px solid #e6e6e6;margin:18px 0}
 .hide{display:none} #empty{padding:20px;color:#888;display:none}
</style>
<div id="nav"><h2>手工测试用例 · ${cases.length} 票</h2>
<input id="q" placeholder="搜票号 / 标题 / tag">
<div id="chips">${chipHtml}</div>
<ol id="list">${nav}</ol></div>
<main>${sections}<p id="empty">无匹配</p></main>
<script>
 const q=document.getElementById('q'),empty=document.getElementById('empty');
 const secs=[...document.querySelectorAll('main section')],items=[...document.querySelectorAll('#list li')];
 const on=new Set();
 function apply(){
  const k=q.value.trim().toLowerCase();
  let n=0;
  for(const s of secs){
   const tagOk=[...on].every(t=>s.dataset.tags.split(' ').includes(t));
   const qOk=!k||s.dataset.key.includes(k);
   const show=tagOk&&qOk;
   s.classList.toggle('hide',!show);
   items[secs.indexOf(s)].classList.toggle('hide',!show);
   if(show)n++;
  }
  empty.style.display=n?'none':'block';
 }
 q.addEventListener('input',apply);
 for(const b of document.querySelectorAll('.chip'))b.addEventListener('click',()=>{
  const t=b.dataset.tag; on.has(t)?on.delete(t):on.add(t); b.classList.toggle('on'); apply();
 });
</script>
</html>`;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const readme = readFileSync(join(DIR, 'README.md'), 'utf8');
  const cases = loadCases();
  if (process.argv.includes('--check')) {
    console.log(`OK ${cases.length} 票`);
  } else {
    writeFileSync(OUT_MD, renderMd(cases, readme), 'utf8');
    writeFileSync(OUT_HTML, renderHtml(cases, readme), 'utf8');
    console.log(`生成 ${cases.length} 票 →\n  ${OUT_MD}\n  ${OUT_HTML}`);
  }
}