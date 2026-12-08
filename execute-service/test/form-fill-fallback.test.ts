import { describe, it, expect } from 'vitest';
import { runFormFill, visualFallbackPrompt, type ControlCandidate, type FormFillAction, type FormFillBridge } from '../src/core/form-fill.js';
import type { Page } from 'playwright';

/** 批量填写：字段在页面上匹配不到 / 填写失败时，回退给 Midscene 视觉操作 */
describe('formFill 视觉回退', () => {
  const action = (type: FormFillAction['type'], field: string, value = ''): FormFillAction => ({ type, field, value });
  const control = (key: number, names: string[]): ControlCandidate =>
    ({ key, names, labels: names, own: [], ownLabels: [], visible: true, enabled: true, viaLabel: false, inputType: 'text' });

  it('回退指令按字段类型生成，字段名与取值原样带入', () => {
    expect(visualFallbackPrompt(action('input', '客户名称', '张三'))).toBe('在「客户名称」输入框中输入「张三」');
    expect(visualFallbackPrompt(action('select', '客户类型', '个人'))).toBe('在「客户类型」下拉框中选择「个人」');
    expect(visualFallbackPrompt(action('check', '协议'))).toBe('勾选「协议」复选框');
    expect(visualFallbackPrompt(action('uncheck', '协议'))).toBe('取消勾选「协议」复选框');
    expect(visualFallbackPrompt(action('radio', '性别', '男'))).toBe('在「性别」中选择「男」');
  });

  it('结构化填写全部成功时不调用回退', async () => {
    const result = await runFormFill(fakePage(), [action('input', '姓名', '张三')], {
      bridge: bridgeWith({ text: [control(1, ['姓名'])] }, { 1: { value: '张三' } }),
      visualFallback: async () => { throw new Error('不应调用'); },
    });
    expect(result.filled.map(f => f.matchedBy)).toEqual(['exact']);
    expect(result.pending).toHaveLength(0);
  });

  it('字段匹配不到时逐个回退；回退成功的记为视觉填写，失败的保留在待确认里', async () => {
    const calls: FormFillAction[] = [];
    const result = await runFormFill(fakePage(), [action('input', '姓名', '张三'), action('select', '客户类型', '个人')], {
      bridge: bridgeWith({ text: [control(1, ['姓名'])] }, { 1: { value: '张三' } }),
      visualFallback: async (pending) => { calls.push(pending); return pending.type === 'select'; },
    });

    expect(calls.map(p => `${p.type}[${p.field}]`)).toEqual(['select[客户类型]']);
    expect(result.filled.map(f => `${f.type}[${f.field}]:${f.matchedBy}`)).toEqual(['input[姓名]:exact', 'select[客户类型]:visual']);
    expect(result.pending).toHaveLength(0);
  });

  it('回退也失败的字段留在待确认清单里，原因说明视觉操作也没完成', async () => {
    const result = await runFormFill(fakePage(), [action('input', '不存在的字段', 'x')], {
      bridge: bridgeWith({ text: [] }, {}),
      visualFallback: async () => false,
    });
    expect(result.filled).toHaveLength(0);
    expect(result.pending).toHaveLength(1);
    expect(result.pending[0].reason).toBe('action_failed');
    expect(result.pending[0].detail).toContain('Midscene');
  });

  it('没有提供回退时保持原行为：匹配不到直接进待确认', async () => {
    const result = await runFormFill(fakePage(), [action('input', '不存在的字段', 'x')], {
      bridge: bridgeWith({ text: [] }, {}),
    });
    expect(result.pending.map(p => p.reason)).toEqual(['not_found']);
  });
});

function fakePage(): Page {
  return {
    locator: () => ({
      fill: async () => {},
      dispatchEvent: async () => {},
      selectOption: async () => {},
      click: async () => {},
      check: async () => {},
      uncheck: async () => {},
    }),
    waitForTimeout: async () => {},
  } as unknown as Page;
}

/** 假的页面桥：按控件类型返回采集结果，按标记号返回控件状态 */
function bridgeWith(byKind: Record<string, ControlCandidate[]>, states: Record<number, unknown>): FormFillBridge {
  return {
    collect: async (kind) => byKind[kind] ?? [],
    read: async (key) => states[key] ?? null,
    clear: async () => {},
  };
}
