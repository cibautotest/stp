# 执行节点 agent 镜像（Java 11）
# 构建：docker build -t <镜像> node-agent
# 可配参数：
#   BASE_IMAGE        运行时基础镜像（内网改为制品库中的同步副本）
#   BUILDER_IMAGE     构建阶段镜像（含 Maven 与 JDK）
#   DOCKER_CLI_IMAGE  提供 docker 命令行二进制的镜像
#   MAVEN_MIRROR      Maven 仓库地址（内网制品库）
# 默认基础镜像使用本机已缓存的镜像源地址，避免每次构建访问 Docker Hub；
# 内网/制品库环境可通过 --build-arg 覆盖为内部镜像地址。
ARG BASE_IMAGE=docker.m.daocloud.io/library/eclipse-temurin:11-jre
ARG BUILDER_IMAGE=docker.m.daocloud.io/library/maven:3.8-eclipse-temurin-11
ARG DOCKER_CLI_IMAGE=docker.m.daocloud.io/library/docker:27-cli

# ── 阶段 1：Maven 构建 ──
FROM ${BUILDER_IMAGE} AS build
ARG MAVEN_MIRROR=
WORKDIR /build
# 指定 Maven 仓库地址时写入全局配置；不指定则使用默认的 Maven 中央仓库
RUN if [ -n "${MAVEN_MIRROR}" ]; then mkdir -p /root/.m2 && printf '%s\n' \
      '<settings><mirrors><mirror><id>mirror</id><mirrorOf>central</mirrorOf><url>'"${MAVEN_MIRROR}"'</url></mirror></mirrors></settings>' \
      > /root/.m2/settings.xml; fi
COPY pom.xml ./
COPY src ./src
# 单元测试在构建机上加权执行（见 verification/evidence.md），镜像构建只打包
RUN mvn -B -q package -DskipTests

# ── 阶段 2：运行时 ──
FROM ${DOCKER_CLI_IMAGE} AS dockercli
FROM ${BASE_IMAGE}
COPY --from=dockercli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=build /build/target/node-agent.jar /app/node-agent.jar
# 作业根目录；宿主机的同名目录挂载到这里
RUN mkdir -p /stp-jobs
ENTRYPOINT ["java", "-jar", "/app/node-agent.jar"]
