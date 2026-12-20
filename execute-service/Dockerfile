# 执行引擎镜像（HTTP 模式与作业模式共用）
# 基于 Dockerfile.base 构建好的基础镜像（已预装 Node / Chrome / 中文字体 / pnpm 依赖），
# 本文件只负责编译并导入 execute-service 源码与 dist，不再重复安装浏览器与系统依赖。
#
# 首次或基础环境变更时先构建基础镜像：
#   docker build -f Dockerfile.base -t stp/execute-base:1.0.0 .
# 日常构建执行镜像：
#   docker build --build-arg BASE_IMAGE=stp/execute-base:1.0.0 -t stp/execute:<版本> .
ARG BASE_IMAGE=stp/execute-base:1.0.0

# ── 阶段 1：在基础镜像中编译 TypeScript（复用基础镜像里的 node_modules）──
FROM ${BASE_IMAGE} AS build
WORKDIR /app
COPY tsconfig.json ./
COPY src ./src
RUN npm run build

# ── 阶段 2：运行时（基础镜像 + 本次编译产物）──
FROM ${BASE_IMAGE}
WORKDIR /app
COPY --from=build /app/dist ./dist
RUN chown -R node:node /app/dist
USER node
EXPOSE 3001

# 默认 HTTP 模式；作业模式改为：npm run job
CMD ["node", "dist/index.js"]
