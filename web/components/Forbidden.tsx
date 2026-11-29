"use client";

import { Button, Stack, Typography } from "@mui/material";
import { useRouter } from "next/navigation";
import { t } from "@/lib/texts";

/** 403 块(YPJ-305,spec 0184 §2.3):页面级守卫内联渲染,URL 保持;仿 not-found.tsx,不依赖浏览器后退。 */
export function Forbidden() {
  const router = useRouter();
  return (
    <Stack spacing={2} alignItems="center" sx={{ py: 12 }}>
      <Typography variant="h4">{t.forbidden.code}</Typography>
      <Typography color="text.secondary">{t.forbidden.body}</Typography>
      <Button variant="contained" onClick={() => router.back()}>
        {t.forbidden.back}
      </Button>
    </Stack>
  );
}
