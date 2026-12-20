# 简化执行引擎镜像配置与使用

## 为什么改

- 当前配置引擎镜像要求"完整地址并带标签"，用户填写镜像名容易触发格式校验错误；页面还暴露了版本号、备注、发布历史等多余概念。
- 当前平台会通过心跳下发 `desiredImage`，agent 自动 `docker pull`，平台还按节点本地镜像匹配来决定是否派发作业；缺少镜像时作业会一直排队等待，而不是直接给出失败结果。
- 用户希望：只配置一个完整镜像名作为执行镜像；不通知执行机拉取；执行时节点本地没有该镜像就直接报错。

## 改什么

> 本变更取代 `openspec/changes/node-agent` 与 `openspec/changes/managed-node-scheduling` 中"节点自动拉取目标镜像、作业按本地镜像匹配派发"的设计与要求。

- 平台：`EngineImageService` 放宽为接受完整镜像名（不强制带标签），页面只保留单个"执行镜像"输入与保存；心跳响应移除 `desiredImage`。
- 平台：`JobQueueService.claim` 不再校验节点本地镜像列表，有空位的在线节点即可领取作业；排队原因不再区分镜像版本。
- node-agent：移除镜像过滤与拉取逻辑及 `STP_ENGINE_IMAGE_PREFIX` 环境变量；`docker run` 固定追加 `--pull=never`，节点本地缺少镜像时启动失败并上报 `START_FAILED`，平台将作业与报告收敛为失败。
- 前端/文档：同步简化页面文案与部署使用说明。

## 影响范围

- `backend/platform-service`（镜像配置、作业领取、排队原因、心跳响应）
- `node-agent`（配置项、心跳、容器启动参数、移除 Images 类）
- `frontend`（执行节点页、执行状态文案常量）
- 无数据库结构变更；`engine_image_versions` 继续保存当前镜像与历史。
- 本地执行机链路与 `execute-service` 运行时代码不变。
