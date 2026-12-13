// YPJ-481(spec 0292 §5 F2/F5):呼叫用户——Slack webhook + Windows toast(零依赖)。
// 通知失败绝不阻断主流程:调用方 catch 后继续。
import { run } from "./proc.mjs";

export async function notify(cfg, { title, lines }) {
  const text = [`*${title}*`, ...lines].join("\n");
  await Promise.allSettled([
    cfg.slackWebhookUrl ? slack(cfg.slackWebhookUrl, text, title) : null,
    cfg.toast ? toast(title, lines) : null,
  ].filter(Boolean));
}

async function slack(url, text, title) {
  await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ text: `${title}\n${text}` }),
    signal: AbortSignal.timeout(15_000),
  });
}

/** WinRT toast:PowerShell 内联,不需要安装任何模块;XML 转义由调用方字符串已去特殊字符保证。 */
async function toast(title, lines) {
  const body = lines.join(" | ").slice(0, 400);
  const script = `
$ErrorActionPreference='Stop'
[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType=WindowsRuntime] > $null
$t=[Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02)
$n=$t.GetElementsByTagName('text')
$n.Item(0).AppendChild($t.CreateTextNode('${esc(title)}')) > $null
$n.Item(1).AppendChild($t.CreateTextNode('${esc(body)}')) > $null
[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('yangzhou QA Runner').Show([Windows.UI.Notifications.ToastNotification]::new($t))
`;
  await run("powershell.exe", ["-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", script], {
    timeoutMs: 20_000,
  });
}

const esc = (s) => String(s).replace(/['"`$\\]/g, "").replace(/[\r\n]+/g, " ");