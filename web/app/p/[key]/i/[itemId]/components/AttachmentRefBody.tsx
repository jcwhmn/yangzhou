"use client";

import { useState } from "react";
import { Box, Chip, Typography } from "@mui/material";

import { parseAttachmentRefs } from "@/lib/attachmentRefs";

import { t } from "@/lib/texts";

/** YPJ-515(spec 0324,方案 B):正文行内附件引用渲染——文本段原样,规范 URL 渲染为行内 chip。 */
export function AttachmentRefBody({
  text,
  onGetUrl,
}: {
  text: string;
  onGetUrl: (attachmentId: string) => Promise<string>;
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

  return (
    <Typography variant="body2" sx={{ whiteSpace: "pre-wrap" }}>
      {missing && (
        <Box component="span" sx={{ display: "block" }} color="text.secondary">
          {t.item.attachmentRefMissing}
        </Box>
      )}
      {segments.map((s, i) =>
        s.kind === "text" ? (
          <span key={i}>{s.value}</span>
        ) : (
          <Chip
            key={i}
            size="small"
            label={t.item.attachmentRefChip}
            sx={{ mx: 0.5, verticalAlign: "middle" }}
            onClick={() => void open(s.attachmentId)}
          />
        ),
      )}
    </Typography>
  );
}
