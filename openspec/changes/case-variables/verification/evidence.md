# 验证证据：case-variables

执行时间：2026-12-13

## 后端

- 编译：`cd backend; mvn -q -pl platform-service -am compile -DskipTests`，退出码 0
- 单元测试：`cd backend; mvn -q -pl platform-service -am test`，退出码 0；42 个测试类共 347 个用例全部通过（其中新增 4 个测试类、新增 33 个用例，覆盖 CV-BE-01 ~ CV-BE-25）
- 迁移脚本：`V20261213__add_case_variables.sql`，484 字节，UTF-8 无 BOM

## 执行引擎

- `cd execute-service; npx tsc --noEmit`，退出码 0（本次未改动执行引擎代码）

## 前端

- 类型检查：`npx vue-tsc --noEmit`，退出码 0
- 单元测试：`npx vitest run`，25 个测试文件、279 个用例全部通过（新增 `placeholderCaseVariables.test.ts` 15 个用例，覆盖 CV-FE-01 ~ CV-FE-08）
- `read_lints`：本次改动的前端文件（`utils/placeholder.ts`、`parameterizeCards.ts`、`composables/`、`components/common/` 下的 7 个组件、`components/code/` 下的 2 个组件、`views/create`、`views/detail`、`views/cases`）均为 0 条诊断

## 接口实测与端到端

容器更新后由用户在本机执行并确认通过（CV-API-01 ~ 07、CV-E2E-01 ~ 09）。响应报文与截图未回填到本目录。

## 顺带发现

- 本机没有 MySQL 命令行客户端（宿主机无 `mysql.exe`，`mysql` 容器内也未找到客户端），无法在容器外直接查询数据库，未执行"存量环境变量里是否有顶层名 `case` / `env`"的数据核对。容器更新并启动后，如遇存量数据冲突，保存该环境时会返回 400 并提示改名。
