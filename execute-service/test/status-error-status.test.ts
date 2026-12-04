import { describe, expect, it } from 'vitest';
import { errorStatusCode } from '../src/api/routes/status.js';
import { ExecutionError, NotFoundError, ValidationError } from '../src/utils/errors.js';

/**
 * 状态查询失败码语义（防止回归）：
 * 平台侧依赖 404 判定「执行机已无该记录」（引擎重启后内存态丢失），
 * 若把内部错误也返回 404，平台会把仍在跑的任务误标为失败。
 */
describe('errorStatusCode', () => {
  it('执行记录不存在 → 404', () => {
    expect(errorStatusCode(new NotFoundError('执行记录不存在: abc'))).toBe(404);
  });

  it('参数校验失败保留 400', () => {
    expect(errorStatusCode(new ValidationError('bad'))).toBe(400);
  });

  it('引擎内部错误 → 500，不伪装成 404', () => {
    expect(errorStatusCode(new ExecutionError('boom'))).toBe(500);
    expect(errorStatusCode(new Error('unexpected'))).toBe(500);
  });
});
