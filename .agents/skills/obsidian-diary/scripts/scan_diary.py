#!/usr/bin/env python3
# 扫描 D:/obsidian/projects/yangzhou/thoughts/ 下未处理日记，供 obsidian-diary skill 使用。
import os, re, sys, glob
sys.stdout.reconfigure(encoding="utf-8")

DIR = r"D:/obsidian/projects/yangzhou/thoughts"

def read_frontmatter(path):
    with open(path, encoding="utf-8") as f:
        text = f.read()
    m = re.match(r"^---\n(.*?)\n---", text, re.S)
    fm = {}
    if m:
        for line in m.group(1).splitlines():
            if ":" in line:
                k, v = line.split(":", 1)
                fm[k.strip()] = v.strip().strip('"')
    return fm, text

def main():
    files = sorted(glob.glob(os.path.join(DIR, "*.md")))
    pending = []
    for p in files:
        fm, text = read_frontmatter(p)
        if fm.get("processed", "false") != "true":
            pending.append((os.path.basename(p), fm.get("summary", "")))
    if not pending:
        print("NO_PENDING")
        return
    for name, summary in pending:
        print(f"{name}\t{summary}")

if __name__ == "__main__":
    main()