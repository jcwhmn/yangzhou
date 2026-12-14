# YPJ-118(spec 0087):web 镜像(两阶段,next standalone)
# BACKEND_URL 是 build 期固化的(next.config.mjs 顶层读 env → 烤进 routes-manifest);
# compose 内 web→api 恒为 http://api:8080,三环境同值,故默认值写死、单镜像通吃
FROM node:22-alpine AS build
WORKDIR /app
# 0237 随手修 YPJ-346 遗留:锁文件真相源已切 pnpm-lock.yaml(packageManager 字段钉版),npm ci 引用已失效
ENV COREPACK_ENABLE_DOWNLOAD_PROMPT=0
RUN corepack enable pnpm
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
# YPJ-495:pnpm-workspace.yaml 携带 overrides(YPJ-468 postcss);缺了它镜像内配置与锁文件不匹配 → frozen 安装拒
RUN pnpm install --frozen-lockfile
COPY . .
ARG BACKEND_URL=http://api:8080
ENV BACKEND_URL=$BACKEND_URL
RUN npx next build

FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY --from=build /app/.next/standalone ./
COPY --from=build /app/.next/static ./.next/static
EXPOSE 3000
CMD ["node", "server.js"]
