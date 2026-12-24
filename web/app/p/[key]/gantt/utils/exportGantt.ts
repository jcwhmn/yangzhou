"use client";

import { toPng } from "html-to-image";

/** YPJ-215(spec 0420):甘特图区捕获 → PNG dataURL;失败抛错由调用方 toast。 */
export async function captureGantt(node: HTMLElement): Promise<string> {
  return toPng(node, { backgroundColor: "white", pixelRatio: 2 });
}

/** dataURL 触发浏览器下载(同 layout.tsx exportXlsx 先例)。 */
export function downloadDataUrl(dataUrl: string, filename: string) {
  const a = document.createElement("a");
  a.href = dataUrl;
  a.download = filename;
  a.click();
}

/** 打印窗口:只放捕获图(满宽),onload 后弹打印对话框(可存 PDF)。 */
export function printDataUrl(dataUrl: string, title: string): boolean {
  const win = window.open("", "_blank");
  // 弹窗被拦截时返回 null → 调用方 toast,不崩页
  if (!win) return false;
  win.document.title = title;
  const img = win.document.createElement("img");
  img.src = dataUrl;
  img.style.width = "100%";
  win.document.body.style.margin = "0";
  win.document.body.appendChild(img);
  img.onload = () => win.print();
  return true;
}
