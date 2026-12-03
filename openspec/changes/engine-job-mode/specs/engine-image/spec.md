## Purpose

把执行引擎构建为自包含的 Linux 容器镜像，使纳管节点无需安装任何依赖即可运行引擎作业。

## ADDED Requirements

### Requirement: 镜像可构建且自包含

`execute-service/Dockerfile` SHALL 以多阶段方式构建，最终镜像包含 Node 运行时、编译后的 `dist`、生产依赖、Google Chrome 稳定版与中日韩字体；SHALL NOT 包含 `.env`、源码与开发依赖。

#### Scenario: 构建镜像
- **WHEN** 在 `execute-service/` 下执行 `docker build`
- **THEN** 得到可在 Linux 上运行的引擎镜像

#### Scenario: 不含密钥文件
- **WHEN** 检查镜像内的文件
- **THEN** 不存在 `.env`

### Requirement: 镜像内以非 root 运行并能启动浏览器

镜像 SHALL 以非 root 用户运行；在 `CHROMIUM_SANDBOX=false` 时 SHALL 能启动 Chrome 并完成一次页面访问。截图中的中文 SHALL 正常显示。

#### Scenario: 启动浏览器
- **WHEN** 在容器内以作业入口执行一条打开网页的用例（`CHROMIUM_SANDBOX=false`）
- **THEN** 浏览器启动成功，用例正常执行

#### Scenario: 中文显示
- **WHEN** 被测页面包含中文
- **THEN** 报告截图中中文不是方块

### Requirement: Chromium 沙箱开关

引擎 SHALL 支持环境变量 `CHROMIUM_SANDBOX`（默认 `true`），并传递给三处浏览器启动的 `chromiumSandbox` 选项。

#### Scenario: 默认值
- **WHEN** 未设置 `CHROMIUM_SANDBOX`
- **THEN** 浏览器以启用沙箱的方式启动，与现状一致

#### Scenario: 容器内关闭
- **WHEN** 设置 `CHROMIUM_SANDBOX=false`
- **THEN** 浏览器以 `chromiumSandbox: false` 启动

### Requirement: 作业模式所需环境变量

作业模式要求提供平台回调相关的全部环境变量（`PLATFORM_BASE_URL`、`PLATFORM_REPORT_UPLOAD_URL`、`PLATFORM_REPORT_PUBLIC_BASE_URL`、`PLATFORM_CALLBACK_URL`、`REPORT_UPLOAD_TOKEN`）；缺失时引擎 SHALL 在执行任何用例前报错退出。

#### Scenario: 缺少上传凭证
- **WHEN** 未提供 `REPORT_UPLOAD_TOKEN`
- **THEN** 引擎启动即报"环境变量配置错误"并退出

### Requirement: 启动脚本跨平台

`package.json` 的 `start` SHALL 可在 Linux 与 Windows 上直接运行；面向 Windows 控制台编码的场景 SHALL 提供单独的 `start:win`。

#### Scenario: Linux 启动
- **WHEN** 在 Linux 容器内执行 `npm start`
- **THEN** 引擎正常启动，不出现 `chcp` 相关错误

### Requirement: 镜像版本与平台版本同号

镜像 tag SHALL 使用平台版本号（构建参数 `IMAGE_TAG`），每个平台版本对应一个引擎镜像版本。

#### Scenario: 构建指定版本
- **WHEN** 以 `IMAGE_TAG=<平台版本>` 构建
- **THEN** 镜像 tag 为该版本号
