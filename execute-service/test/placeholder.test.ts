import { describe, it, expect } from 'vitest';
import { scan, names, contains, render, renderTaskInput, cacheIdFor, loginCacheIdFor } from '../src/core/placeholder.js';

/**
 * 占位符渲染单测。用例与后端 PlaceholderScannerTest / ParameterServiceTest 的样例逐条对应，
 * 任一侧新增用例必须同步另一侧（design D2：Java/TS 各一份逻辑，用对称测试保证一致）。
 */
describe('placeholder scan', () => {
  it('基本占位：识别 ${name}', () => {
    expect(names('输入 ${custName} 再输入 ${orderId}')).toEqual(['custName', 'orderId']);
    expect(contains('输入 ${custName}')).toBe(true);
  });

  it('$${name} 为转义，不计入占位符', () => {
    expect(names('输入 $${custName}')).toEqual([]);
    expect(contains('输入 $${custName}')).toBe(false);
  });

  it('空内容 / 未闭合的 ${ 不识别', () => {
    expect(names('${} $ ${')).toEqual([]);
    expect(contains('${}')).toBe(false);
  });

  it('嵌套路径与数组下标（中文 key、全角括号）', () => {
    expect(names('输入 ${贷款[0].主贷人.姓名}')).toEqual(['贷款[0].主贷人.姓名']);
    expect(names('输入 ${贷款[10].贷款期限（月）}')).toEqual(['贷款[10].贷款期限（月）']);
  });

  it('语法非法的路径仍被识别（由查表失败兜底为未解析）', () => {
    expect(names('${贷款[01].贷款编号}')).toEqual(['贷款[01].贷款编号']);
    expect(render('${贷款[01].贷款编号}', { '贷款[0].贷款编号': '1212' })).toBe('${贷款[01].贷款编号}');
  });

  it('转义后紧跟占位符：只识别未转义的一个', () => {
    expect(names('$${a} 和 ${b}')).toEqual(['b']);
  });

  it('三个/四个 $ 时从第三个起视为转义', () => {
    expect(names('$$$${a}')).toEqual([]);
    expect(names('$$${a}')).toEqual([]);
  });

  it('内容超过 500 字符不识别（避免病态输入）', () => {
    expect(names('${' + 'a'.repeat(500) + '}')).toHaveLength(1);
    expect(names('${' + 'a'.repeat(501) + '}')).toEqual([]);
  });

  it('名称去重且保持首次出现顺序；null/空安全', () => {
    expect(names('${b} ${a} ${b}')).toEqual(['b', 'a']);
    expect(names(null as unknown as string)).toEqual([]);
    expect(contains(null as unknown as string)).toBe(false);
    expect(contains('')).toBe(false);
  });

  it('切分 token：文本 / 转义 / 占位符', () => {
    const tokens = scan('A $${x} B ${y} C');
    expect(tokens.map((t) => t.type)).toEqual(['text', 'escape', 'text', 'placeholder', 'text']);
    expect(tokens[1].name).toBe('x');
    expect(tokens[3].name).toBe('y');
    expect(tokens.map((t) => t.text).join('')).toBe('A $${x} B ${y} C');
  });
});

describe('placeholder render', () => {
  it('基本替换', () => {
    expect(render('输入 ${custName}', { custName: '张三' })).toBe('输入 张三');
  });

  it('转义输出字面量 ${name}，且不参与解析', () => {
    expect(render('输入 $${custName}', { custName: '张三' })).toBe('输入 ${custName}');
  });

  it('查不到路径时原样保留', () => {
    expect(render('${a b} ${nope}', {})).toBe('${a b} ${nope}');
  });

  it('嵌套路径按扁平表替换', () => {
    const params = { '贷款[0].贷款编号': '1212', '贷款[0].主贷人.姓名': '444' };
    expect(render('输入 ${贷款[0].贷款编号} / ${贷款[0].主贷人.姓名}', params)).toBe('输入 1212 / 444');
    expect(render('输入 ${贷款[0].主贷人}', params)).toBe('输入 ${贷款[0].主贷人}');
  });

  it('单遍不递归：值里的 ${...} 不再展开', () => {
    expect(render('${a}', { a: '${b}', b: 'x' })).toBe('${b}');
  });

  it('未解析占位符原样保留', () => {
    expect(render('输入 ${nope}', {})).toBe('输入 ${nope}');
  });

  it('未下发 params 等价于原文', () => {
    expect(render('输入 ${custName}')).toBe('输入 ${custName}');
    expect(render('abc')).toBe('abc');
  });

  it('null / undefined 安全', () => {
    expect(render(null)).toBe('');
    expect(render(undefined)).toBe('');
  });

  it('与后端 ParameterService 优先级样例对应：解析后的值表直接渲染', () => {
    // 后端：overrides > env > default，引擎只负责按值表渲染
    const params = { custName: '王五', adminUser: 'zhangsan', baseUrl: 'http://uat' };
    expect(render('${adminUser}@${baseUrl} 输入 ${custName}', params)).toBe('zhangsan@http://uat 输入 王五');
  });
});

describe('renderTaskInput', () => {
  const base = {
    nlp: '输入 ${custName}',
    yamlScript: 'web:\n  url: ${baseUrl}/order',
    script: "await stp.fill(page, [], 'x', '${custName}');",
    targetUrl: '${baseUrl}/order',
    loginMethod: {
      id: 'lm-1',
      type: 'local' as const,
      loginUrl: '${baseUrl}/login',
      username: '${adminUser}',
      password: '${adminPwd}',
      stepsNlp: '输入 ${adminPwd}',
      yamlScript: '- aiInput: 密码\n  value: ${adminPwd}',
    },
  };
  const params = { custName: '张三', baseUrl: 'http://uat', adminUser: 'lisi', adminPwd: 'pw' };

  it('渲染 nlp / yamlScript / script / targetUrl / 登录方式五字段', () => {
    const out = renderTaskInput(base, params);
    expect(out.nlp).toBe('输入 张三');
    expect(out.yamlScript).toBe('web:\n  url: http://uat/order');
    expect(out.script).toContain("'张三'");
    expect(out.targetUrl).toBe('http://uat/order');
    expect(out.loginMethod).toMatchObject({ loginUrl: 'http://uat/login', username: 'lisi', password: 'pw', stepsNlp: '输入 pw', yamlScript: '- aiInput: 密码\n  value: pw' });
    expect(out.unresolved).toEqual([]);
  });

  it('未解析占位符进入 unresolved 并原样保留', () => {
    const out = renderTaskInput({ nlp: '输入 ${nope}' }, {});
    expect(out.nlp).toBe('输入 ${nope}');
    expect(out.unresolved).toEqual(['nope']);
  });

  it('未下发 params 时渲染结果与原文一致', () => {
    const out = renderTaskInput(base);
    expect(out.nlp).toBe(base.nlp);
    expect(out.yamlScript).toBe(base.yamlScript);
    expect(out.script).toBe(base.script);
    expect(out.targetUrl).toBe(base.targetUrl);
    expect(out.loginMethod).toEqual(base.loginMethod);
    expect(out.unresolved).toEqual(['custName', 'baseUrl', 'adminUser', 'adminPwd']);
  });

  it('原对象不被修改', () => {
    renderTaskInput(base, params);
    expect(base.nlp).toBe('输入 ${custName}');
    expect(base.loginMethod.username).toBe('${adminUser}');
  });
});

describe('cache id', () => {
  it('无 cacheKey → 沿用 caseId / login_{id}', () => {
    expect(cacheIdFor('c1', undefined)).toBe('c1');
    expect(cacheIdFor('c1', '')).toBe('c1');
    expect(loginCacheIdFor('lm-1', undefined)).toBe('login_lm-1');
  });

  it('有 cacheKey → caseId__{cacheKey} / login_{id}__{cacheKey}', () => {
    expect(cacheIdFor('c1', 'env_e1')).toBe('c1__env_e1');
    expect(loginCacheIdFor('lm-1', 'base')).toBe('login_lm-1__base');
  });
});
