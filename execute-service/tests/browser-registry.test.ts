/**
 * BrowserRegistry 簿记逻辑单测（不启动真实浏览器，用假 Browser 对象）
 * 覆盖点：
 *   - launch 后按 executionId 登记；浏览器自行断开时自动注销
 *   - closeExecution 只关闭该次执行的浏览器，不影响其它执行
 *   - closeAll 关闭全部；重复关闭幂等
 */
import { describe, it, expect } from 'vitest';
import { EventEmitter } from 'node:events';
import { BrowserRegistry } from '../src/core/browser-registry.js';

function fakeBrowser() {
  const b: any = new EventEmitter();
  b.closed = 0;
  b.close = async () => { b.closed += 1; b.emit('disconnected'); };
  return b;
}

describe('BrowserRegistry', () => {
  it('launch 后登记，浏览器断开时自动注销', async () => {
    const reg = new BrowserRegistry(async () => fakeBrowser());
    const b = await reg.launch('e1', {} as any);
    expect(reg.count('e1')).toBe(1);
    expect(reg.count('e2')).toBe(0);
    b.emit('disconnected');
    expect(reg.count('e1')).toBe(0);
  });

  it('closeExecution 仅关闭指定执行的浏览器', async () => {
    const a = fakeBrowser();
    const c = fakeBrowser();
    const pool = [a, c];
    const reg = new BrowserRegistry(async () => pool.shift()!);
    await reg.launch('e1', {} as any);
    await reg.launch('e2', {} as any);
    await reg.closeExecution('e1');
    expect(a.closed).toBe(1);
    expect(c.closed).toBe(0);
    expect(reg.count('e1')).toBe(0);
    expect(reg.count('e2')).toBe(1);
  });

  it('closeAll 关闭全部且重复调用幂等；close 吞掉异常', async () => {
    const b1 = fakeBrowser();
    const b2: any = fakeBrowser();
    b2.close = async () => { throw new Error('boom'); };
    const pool = [b1, b2];
    const reg = new BrowserRegistry(async () => pool.shift()!);
    await reg.launch('e1', {} as any);
    await reg.launch('e2', {} as any);
    await reg.closeAll();
    expect(b1.closed).toBe(1);
    expect(reg.count('e1')).toBe(0);
    expect(reg.count('e2')).toBe(0);
    await reg.closeAll();
    expect(b1.closed).toBe(1);
  });

  it('同一执行多次 launch 均被登记并一起关闭', async () => {
    const pool = [fakeBrowser(), fakeBrowser()];
    const reg = new BrowserRegistry(async () => pool.shift()!);
    await reg.launch('e1', {} as any);
    await reg.launch('e1', {} as any);
    expect(reg.count('e1')).toBe(2);
    await reg.closeExecution('e1');
    expect(pool.every((b) => b.closed === 1)).toBe(true);
  });
});
