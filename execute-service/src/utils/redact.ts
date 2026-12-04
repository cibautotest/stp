/**
 * 配置对象脱敏：用于启动日志，避免密码/令牌进入日志。
 * - 键名命中敏感词 → 值替换为 ***
 * - 键名以 url 结尾且值形如 scheme://user:pass@host → 仅遮蔽凭据部分
 * 递归处理嵌套对象与数组，不修改原对象。
 */
const SECRET_KEY = /password|passwd|secret|token|api[-_]?key|authorization|credential/i;
const URL_KEY = /url$/i;
const URL_CREDENTIALS = /^([a-z][a-z0-9+.-]*:\/\/)([^@/\s]+)@/i;

function redactString(key: string, value: string): string {
  if (SECRET_KEY.test(key)) return '***';
  if (URL_KEY.test(key)) return value.replace(URL_CREDENTIALS, '$1***@');
  return value;
}

export function redactSecrets<T>(value: T): T {
  if (Array.isArray(value)) {
    return value.map((item) => redactSecrets(item)) as unknown as T;
  }
  if (value && typeof value === 'object') {
    const out: Record<string, unknown> = {};
    for (const [key, inner] of Object.entries(value as Record<string, unknown>)) {
      out[key] = typeof inner === 'string' ? redactString(key, inner) : redactSecrets(inner);
    }
    return out as T;
  }
  return value;
}
