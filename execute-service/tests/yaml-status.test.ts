import { describe, it, expect } from 'vitest';
import { deriveYamlRunStatus } from '../src/core/yaml-status.js';

describe('deriveYamlRunStatus', () => {
  it('空结果按现状视为完成', () => {
    expect(deriveYamlRunStatus(undefined)).toBe('completed');
    expect(deriveYamlRunStatus({ result: {} })).toBe('completed');
    expect(deriveYamlRunStatus({ result: [] })).toBe('completed');
  });

  it('全部为普通输出值时视为完成', () => {
    expect(
      deriveYamlRunStatus({ result: { 登录: 123, 查询: 'ok', 第三步: undefined } }),
    ).toBe('completed');
  });

  it('断言结果 pass=false 时判定失败', () => {
    expect(
      deriveYamlRunStatus({ result: { 校验: { pass: false, thought: 't', message: 'm' } } }),
    ).toBe('failed');
    expect(
      deriveYamlRunStatus({ result: { 校验: { pass: true, thought: 't', message: 'm' } } }),
    ).toBe('completed');
  });

  it('结果项带 error 或失败状态时判定失败', () => {
    expect(deriveYamlRunStatus({ result: { a: { status: 'error', error: 'boom' } } })).toBe('failed');
    expect(deriveYamlRunStatus({ result: { a: { status: 'failed' } } })).toBe('failed');
    expect(deriveYamlRunStatus({ result: { a: { error: new Error('x') } } })).toBe('failed');
  });

  it('数组形态结果中任务或步骤失败时判定失败', () => {
    expect(
      deriveYamlRunStatus({
        result: [
          { name: 't1', status: 'passed', steps: [] },
          { name: 't2', status: 'failed', steps: [] },
        ],
      }),
    ).toBe('failed');
    expect(
      deriveYamlRunStatus({
        result: [
          { name: 't1', status: 'passed', steps: [{ index: 1, status: 'failed', error: 'e' }] },
        ],
      }),
    ).toBe('failed');
    expect(
      deriveYamlRunStatus({
        result: [{ name: 't1', status: 'passed', steps: [{ index: 1, status: 'passed' }] }],
      }),
    ).toBe('completed');
  });

  it('值为 null 或非对象的结果项不误判', () => {
    expect(deriveYamlRunStatus({ result: { a: null, b: 42, c: 'text' } })).toBe('completed');
  });
});
