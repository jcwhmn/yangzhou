"use client";

import { useState } from "react";
import { Box, Typography } from "@mui/material";

import { parseAttachmentRefs } from "@/lib/attachmentRefs";

import type { AttachmentDto } from "../types";

import { t } from "@/lib/texts";

/** YPJ-515(spec 0324)+ YPJ-564(spec 0333):正文切段三型渲染——文本原样,通用 URL 可点,规范附件 URL 显文件名 link。 */
export function AttachmentRefBody({
  text,
  onGetUrl,
  attachments,
}: {
  text: string;
  onGetUrl: (attachmentId: string) => Promise<string>;
  attachments: AttachmentDto[];
}) {
  const segments = parseAttachmentRefs(text);
  const [missing, setMissing] = useState(false);

  if (segments.every((s) => s.kind === "text")) {
    return (
      <Typography variant="body2" sx={{ whiteSpace: "pre-wrap" }}>
        {text}
      </Typography>
    );
  }

  const open = async (attachmentId: string) => {
    try {
      window.open(await onGetUrl(attachmentId), "_blank");
    } catch {
      setMissing(true);
    }
  };

  const filenameOf = (attachmentId: string) =>
    attachments.find((a) => a.attachmentId === attachmentId)?.filename;

  return (
    <Typography variant="body2" sx={{ whiteSpace: "pre-wrap" }}>
      {missing && (
        <Box component="span" sx={{ display: "block" }} color="text.secondary">
          {t.item.attachmentRefMissing}
        </Box>
      )}
      {segments.map((s, i) => {
        if (s.kind === "text") return <span key={i}>{s.value}</span>;
        if (s.kind === "url")
          return (
            // YPJ-564:只认 http/https(解析器保证),新标签 + noopener
            <Box
              key={i}
              component="a"
              href={s.value}
              target="_blank"
              rel="noopener noreferrer"
              sx={{ wordBreak: "break-all" }}
            >
              {s.value}
            </Box>
          );
        const filename = filenameOf(s.attachmentId);
        return (
          // 文件名命中显文件名,未命中降级短 id(点击失败走既有 missing 提示)
          <Box
            key={i}
            component="a"
            role="button"
            tabIndex={0}
            onClick={() => void open(s.attachmentId)}
            sx={{
              mx: 0.5,
              color: filename ? "primary.main" : "text.secondary",
              textDecoration: "underline",
              cursor: "pointer",
              verticalAlign: "middle",
            }}
          >
            {filename ?? s.attachmentId.slice(0, 8)}
          </Box>
        );
      })}
    </Typography>
  );
}
