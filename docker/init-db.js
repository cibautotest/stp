#!/usr/bin/env node
/**
 * STP 数据库幂等初始化
 *
 * 用法：node docker/init-db.js [--container stp-mysql] [--mysql "C:\path\mysql.exe"]
 *
 * 做什么：
 *   1. 合并 init.sql + 全部 V*.sql（去 BOM）为一份脚本；
 *   2. 以 --force 方式执行：init.sql 被原地维护过，与 V 脚本存在"重复列/重复索引"，
 *      MySQL 不支持 ADD COLUMN IF NOT EXISTS，这类"已存在"错误（1050/1060/1061/1091）可以安全跳过；
 *   3. 其它错误（语法错误、缺表等）原样抛出并以非 0 退出；
 *   4. 最后按清单校验最终表结构，缺任何一项都判失败。
 *
 * 执行通道：优先 docker exec 进容器；容器不存在时回退到本机 mysql.exe（都不可用则报错）。
 */
const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

const ROOT = path.resolve(__dirname, '..');
const SQL_DIR = path.join(ROOT, 'backend', 'platform-service', 'src', 'main', 'resources', 'sql');

const args = process.argv.slice(2);
const argOf = (k, d) => { const i = args.indexOf(k); return i >= 0 && args[i + 1] ? args[i + 1] : d; };
const CONTAINER = argOf('--container', 'stp-mysql');
const MYSQL_EXE = argOf('--mysql', '');
const HOST = argOf('--host', '127.0.0.1');
const PORT = argOf('--port', '3306');
const USER = argOf('--user', 'root');
const PASS = argOf('--password', process.env.MYSQL_PASS || 'cib@1234');
const DB = argOf('--db', 'uitest');

// 可安全忽略的"已存在"类错误码
const BENIGN_ERRORS = new Set(['1050', '1060', '1061', '1091']);

// 最终结构校验清单：[表, 列]，表级检查用列 = null
const REQUIRED = [
  ['projects', null], ['projects', 'execute_service_url'], ['projects', 'traffic_tagging_enabled'],
  ['projects', 'skywalking_graphql_url'], ['projects', 'api_exchange_kafka_enabled'],
  ['test_cases', null], ['test_cases', 'execution_mode'], ['test_cases', 'directory_id'],
  ['test_cases', 'cache_content'], ['test_cases', 'login_method_id'], ['test_cases', 'script_status'],
  ['ai_config', null], ['ai_config', 'code_screenshot_mode'],
  ['reports', null], ['reports', 'directory_id'], ['reports', 'execution_id'],
  ['execution_record', null], ['execution_record', 'execute_service_url'], ['execution_record', 'dispatched_content_hash'],
  ['users', null], ['users', 'execute_service_url'], ['user_projects', null],
  ['test_plans', null], ['test_plan_cases', null],
  ['case_directories', null], ['login_methods', null], ['root_cause_analysis', null],
  ['api_exchange', null], ['api_exchange', 'report_id'], ['api_exchange', 'request_body_base64'],
  ['environments', null], ['environments', 'base_url'], ['environments', 'variables'], ['environments', 'default_login_method_id'],
  ['projects', 'last_environment_id'], ['test_cases', 'environment_id'], ['login_methods', 'yaml_script'],
  ['case_caches', null], ['scheduled_task_run', null], ['scheduled_task_cases', null],
  ['scheduled_tasks', null], ['scheduled_tasks', 'environment_id'], ['QRTZ_JOB_DETAILS', null],
];

function mergeSql() {
  let s = `USE ${DB};\n`;
  const strip = (t) => t.replace(/^\uFEFF/, '');
  s += strip(fs.readFileSync(path.join(SQL_DIR, 'init.sql'), 'utf8'));
  fs.readdirSync(SQL_DIR)
    .filter((f) => /^V.*\.sql$/.test(f))
    .sort()
    .forEach((f) => { s += '\n' + strip(fs.readFileSync(path.join(SQL_DIR, f), 'utf8')); });
  return s;
}

function buildArgs(extra) {
  return ['-h', HOST, '-P', PORT, `-u${USER}`, `-p${PASS}`, '--default-character-set=utf8mb4', ...extra];
}

function run(cmd, argv, input) {
  const r = spawnSync(cmd, argv, { input, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  return { status: r.status, stdout: r.stdout || '', stderr: r.stderr || '' };
}

function query(sql) {
  if (useDocker) {
    return run('docker', ['exec', '-i', CONTAINER, 'mysql', ...buildArgs(['-N', '-B', '-e', sql])]);
  }
  return run(MYSQL_EXE, [...buildArgs(['-N', '-B', '-e', sql])]);
}

// ---- 选择执行通道 ----
let useDocker = false;
const inspect = run('docker', ['inspect', CONTAINER, '--format', '{{.State.Running}}']);
if (inspect.status === 0 && inspect.stdout.trim() === 'true') {
  useDocker = true;
  console.log(`[init-db] via docker container ${CONTAINER}`);
} else if (MYSQL_EXE && fs.existsSync(MYSQL_EXE)) {
  console.log(`[init-db] via local mysql client`);
} else {
  console.error(`[init-db][ERROR] container "${CONTAINER}" not running and no mysql.exe found. Start it first: cd docker && docker compose up -d`);
  process.exit(1);
}

// ---- 连通性 ----
const ping = query('SELECT 1;');
if (ping.status !== 0) {
  console.error('[init-db][ERROR] cannot connect to MySQL:\n' + ping.stderr.replace(/Using a password.*\n?/, ''));
  process.exit(1);
}

// ---- 结构校验（幂等依据：校验通过即视为已初始化，避免"半初始化"被误判为完成） ----
function verifySchema() {
  const checks = REQUIRED.map(([t, c]) =>
    c === null
      ? `SELECT CONCAT('${t}:', COUNT(*)) FROM information_schema.tables WHERE table_schema='${DB}' AND table_name='${t}';`
      : `SELECT CONCAT('${t}.${c}:', COUNT(*)) FROM information_schema.columns WHERE table_schema='${DB}' AND table_name='${t}' AND column_name='${c}';`
  ).join(' ');
  const idxCheck = `SELECT CONCAT('api_exchange.uk_execution_request:', COUNT(DISTINCT index_name)) FROM information_schema.statistics WHERE table_schema='${DB}' AND table_name='api_exchange' AND index_name='uk_api_exchange_execution_request';`;
  const chk = query(checks + ' ' + idxCheck);
  const missing = chk.stdout.split(/\r?\n/).filter((l) => /:0$/.test(l.trim())).map((l) => l.trim().replace(/:0$/, ''));
  return { ok: chk.status === 0 && missing.length === 0, missing, stderr: chk.stderr };
}

if (verifySchema().ok) {
  console.log(`[init-db] schema already complete, skip.`);
  process.exit(0);
}

// ---- 执行合并脚本 ----
// 注意：必须通过 stdin 喂给 mysql，而不是 -e "source file"。
// 实测 mysql 客户端在 source 模式下即使带 --force，遇到首个错误后也会停止读取后续语句。
const merged = mergeSql();
let exec;
if (useDocker) {
  exec = run('docker', ['exec', '-i', CONTAINER, 'mysql', ...buildArgs(['--force'])], merged);
} else {
  exec = run(MYSQL_EXE, [...buildArgs(['--force'])], merged);
}

const errLines = exec.stderr.split(/\r?\n/).filter((l) => /^ERROR \d+/.test(l));
const fatal = errLines.filter((l) => !BENIGN_ERRORS.has((l.match(/^ERROR (\d+)/) || [])[1]));
console.log(`[init-db] executed ${Buffer.byteLength(merged)} bytes, skipped ${errLines.length} already-applied statement(s).`);
if (fatal.length) {
  console.error('[init-db][ERROR] unexpected SQL errors:\n' + fatal.join('\n'));
  process.exit(1);
}

// ---- 结构校验 ----
const verdict = verifySchema();
const tables = query(`SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${DB}';`).stdout.trim();
if (!verdict.ok) {
  console.error('[init-db][ERROR] schema verification failed, missing:\n  ' + (verdict.missing.join('\n  ') || verdict.stderr));
  process.exit(1);
}
console.log(`[init-db] OK: ${tables} tables, ${REQUIRED.length + 1} structure checks passed.`);
