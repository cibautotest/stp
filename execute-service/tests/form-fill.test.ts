import { describe, it, expect, vi } from 'vitest';
import { chromium, type Browser, type Page } from 'playwright';
import {
  FORM_FILL_PREFIX,
  formatFormFillInstruction,
  isFormFillInstruction,
  parseFormFillInstruction,
  parseFormFillItem,
  pickCandidate,
  pickOption,
  pickRadio,
  describeFormFillFailure,
  runFormFill,
  type ControlCandidate,
} from '../src/core/form-fill.js';
import { YamlRunner } from '../src/core/yaml-runner.js';
import type { YamlDoc } from '../src/models/test-case.js';

/**
 * 表单批量填写（formFill）单测
 *   1. 纯逻辑：步骤描述 / YAML 解析、控件与选项匹配、待确认文案；
 *   2. 真实 Chrome（page.setContent）：按 label / placeholder / aria-label / 表格行首文字匹配输入框、
 *      原生 select、复选框、单选框、组件库隐藏原生 input 的复选框、受控输入框、异步渲染、
 *      歧义 / 不存在 / 禁用 / 选项缺失，以及"先填完唯一匹配项再统一报告待确认项"；
 *   3. YamlRunner 接入：自定义步骤识别、分段执行、NLP 行级识别。
 */

const ctrl = (over: Partial<ControlCandidate> = {}): ControlCandidate => {
  const names = over.names ?? ['姓名']
  const own = over.own ?? []
  // 未单独给出页面原文时，原文与归一化名字相同
  return { key: 1, names, own, visible: true, enabled: true, ...over, labels: over.labels ?? names, ownLabels: over.ownLabels ?? own }
};
const radio = (names: string[], own: string, over: Partial<ControlCandidate> = {}) =>
  ctrl({ names, own: [own], ...over });
const fields = (list: Array<{ field: string }>) => list.map(p => p.field);

describe('步骤描述解析', () => {
  it('识别"批量填写："开头的行', () => {
    expect(isFormFillInstruction('批量填写：输入[姓名]=张三')).toBe(true);
    expect(isFormFillInstruction('  批量填写 : 输入[姓名]=张三')).toBe(true);
    expect(isFormFillInstruction('输入[姓名]=张三')).toBe(false);
    expect(isFormFillInstruction('在批量填写页面上点击保存')).toBe(false);
    expect(isFormFillInstruction('')).toBe(false);
  });

  it('解析全部五种动作，值里可以带冒号和等号', () => {
    expect(parseFormFillInstruction('批量填写：输入[姓名]=张三；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=男'))
      .toEqual([
        { type: 'input', field: '姓名', value: '张三' },
        { type: 'select', field: '用户类型', value: '企业用户' },
        { type: 'check', field: '协议', value: '' },
        { type: 'uncheck', field: '通知', value: '' },
        { type: 'radio', field: '性别', value: '男' },
      ]);
    expect(parseFormFillInstruction('批量填写：输入[备注]=时间: 12:00=OK')[0].value).toBe('时间: 12:00=OK');
  });

  it('格式不对时抛错并指出是哪一段', () => {
    expect(() => parseFormFillInstruction('批量填写：输入[姓名]=张三；点击[保存]')).toThrow(/点击\[保存\]/);
    expect(() => parseFormFillInstruction('批量填写：')).toThrow(/为空/);
  });

  it('与 formatFormFillInstruction 互逆', () => {
    const actions = parseFormFillInstruction('批量填写：输入[姓名]=张三；勾选[协议]；单选[性别]=女');
    expect(formatFormFillInstruction(actions)).toBe(`${FORM_FILL_PREFIX}：输入[姓名]=张三；勾选[协议]；单选[性别]=女`);
    expect(formatFormFillInstruction([])).toBe('批量填写：');
  });

  it('解析 YAML 配置：数组、actions 包装、类型别名', () => {
    const fromArray = parseFormFillItem({ formFill: [{ type: 'input', field: '姓名', value: '张三' }] });
    expect(fromArray).toEqual([{ type: 'input', field: '姓名', value: '张三' }]);
    const wrapped = parseFormFillItem({ formFill: { actions: [
      { type: 'TEXT', label: '备注', value: 'x' }, { type: 'checkbox', field: '协议' }, { type: 'option', field: '类型', value: 'A' },
    ] } });
    expect(wrapped).toEqual([
      { type: 'input', field: '备注', value: 'x' },
      { type: 'check', field: '协议', value: '' },
      { type: 'select', field: '类型', value: 'A' },
    ]);
  });

  it('YAML 配置不合法时抛错', () => {
    expect(() => parseFormFillItem({ formFill: [] })).toThrow(/缺少动作列表/);
    expect(() => parseFormFillItem({ formFill: [{ type: 'drag', field: 'x' }] })).toThrow(/第 1 个动作类型不支持/);
    expect(() => parseFormFillItem({ formFill: [{ type: 'input' }] })).toThrow(/缺少 field/);
  });
});

describe('控件匹配', () => {
  it('名字完全一致优先，其次唯一一个互相包含的', () => {
    const list = [ctrl({ key: 1, names: ['手机号'] }), ctrl({ key: 2, names: ['联系电话'] })];
    expect(pickCandidate(list, '手机号')).toEqual({ candidate: list[0], matchedBy: 'exact' });
    expect(pickCandidate(list, '手机')).toEqual({ candidate: list[0], matchedBy: 'contains' });
    expect(pickCandidate(list, '联系')).toEqual({ candidate: list[1], matchedBy: 'contains' });
  });

  it('匹配到多个可见控件 → ambiguous，并列出候选', () => {
    const list = [ctrl({ key: 1, names: ['所属机构'] }), ctrl({ key: 2, names: ['所属机构'], visible: false }), ctrl({ key: 3, names: ['所属机构'] })];
    expect(pickCandidate(list, '所属机构')).toEqual({ pending: { field: '所属机构', reason: 'ambiguous', candidates: ['所属机构', '所属机构'] } });
    // 多个里只有一个可见可用 → 用它
    const one = [list[0], list[1]];
    expect(pickCandidate(one, '所属机构')).toEqual({ candidate: list[0], matchedBy: 'exact' });
  });

  it('对上了但不可见 / 禁用 → not_interactive；没对上 → not_found', () => {
    expect(pickCandidate([ctrl({ visible: false })], '姓名')).toEqual({ pending: { field: '姓名', reason: 'not_interactive', candidates: ['姓名'] } });
    expect(pickCandidate([ctrl({ enabled: false })], '姓名')).toMatchObject({ pending: { reason: 'not_interactive' } });
    expect(pickCandidate([ctrl()], '年龄')).toEqual({ pending: { field: '年龄', reason: 'not_found', candidates: [] } });
    expect(pickCandidate([ctrl()], '  ')).toMatchObject({ pending: { reason: 'not_found' } });
  });

  it('单选框：先按分组名找到组，再按选项名找到唯一一个', () => {
    const group = [radio(['性别', 'sex'], '男'), radio(['性别', 'sex'], '女'), radio(['在职状态', 'job'], '在职')];
    expect(pickRadio(group, '性别', '女')).toEqual({ candidate: group[1], matchedBy: 'exact' });
    expect(pickRadio(group, '性别', '男 ')).toMatchObject({ candidate: { key: 1 } });
    expect(pickRadio(group, '性别', '未知')).toEqual({ pending: { field: '性别', reason: 'value_not_found', candidates: ['男', '女'] } });
    expect(pickRadio(group, '血型', 'A')).toMatchObject({ pending: { reason: 'not_found' } });
    // 分组名对上多组（"类型"同时对上"用户类型"和"客户类型"）→ 有歧义
    expect(pickRadio([...group, radio(['用户类型'], '是'), radio(['客户类型'], '否')], '类型', '是'))
      .toEqual({ pending: { field: '类型', reason: 'ambiguous', candidates: ['用户类型', '客户类型'] } });
    expect(pickRadio([radio(['性别'], '男', { enabled: false })], '性别', '男')).toMatchObject({ pending: { reason: 'not_interactive' } });
  });

  it('select 选项：文字完全一致优先，其次唯一一个互相包含的，禁用项不算', () => {
    const options = [
      { index: 0, text: '请选择', value: '', disabled: false },
      { index: 1, text: '企业 用户', value: 'ent', disabled: false },
      { index: 2, text: '企业用户（已停用）', value: 'old', disabled: true },
      { index: 3, text: '个人用户', value: 'personal', disabled: false },
    ];
    expect(pickOption(options, '企业用户')).toEqual({ index: 1, matchedBy: 'exact' });
    expect(pickOption(options, '个人')).toEqual({ index: 3, matchedBy: 'contains' });
    expect(pickOption(options, '上海')).toBeNull();
    expect(pickOption(options, '')).toBeNull();
    // 两个可用选项都包含"个人" → 有歧义（待确认并列出候选），不替用户猜
    expect(pickOption([options[0], options[3], { index: 4, text: '个人企业', value: 'x', disabled: false }], '个人')).toEqual({ ambiguous: true });
    // 禁用项不参与：唯一可用的那个仍然唯一
    expect(pickOption([options[1], options[2]], '企业')).toEqual({ index: 1, matchedBy: 'contains' });
  });
});

describe('待确认文案', () => {
  it('先说已填写哪些，再逐条列出待确认项、原因和候选', () => {
    const text = describeFormFillFailure({
      durationMs: 1,
      filled: [{ type: 'input', field: '姓名', value: '张三', matchedBy: 'exact' }],
      pending: [
        { type: 'input', field: '所属机构', value: 'X', reason: 'ambiguous', candidates: ['所属机构', '所属机构（母公司）'] },
        { type: 'select', field: '用户类型', value: 'VIP', reason: 'value_not_found', candidates: ['企业用户', '个人用户'] },
        { type: 'input', field: '邮箱', value: 'a@b.c', reason: 'action_failed', candidates: [], detail: '超时' },
      ],
    });
    expect(text).toContain('已填写 1 个字段（输入[姓名]），有 3 个字段需要确认');
    expect(text).toContain('- 输入[所属机构]=X：匹配到多个控件，无法确定是哪一个（候选：所属机构、所属机构（母公司））');
    expect(text).toContain('- 选择[用户类型]=VIP：要选的值在选项里不存在（候选：企业用户、个人用户）');
    expect(text).toContain('- 输入[邮箱]=a@b.c：操作失败 超时');
  });
});

// ── 真实 Chrome 集成 ───────────────────────────────────────────────

const FORM_HTML = `
<form>
  <div class="form-item"><label for="name">姓名</label><input id="name" type="text"></div>
  <div class="form-item"><label for="phone">手机号</label><input id="phone" type="text"></div>
  <input id="email" type="text" placeholder="邮箱">
  <input id="nick" type="text" aria-label="昵称">
  <table><tr><th>所属部门</th><td><input id="dept" type="text"></td></tr></table>
  <div class="form-item"><label for="utype">用户类型</label>
    <select id="utype"><option value="">请选择</option><option value="ent">企业用户</option><option value="personal">个人用户</option></select></div>
  <label><input id="agree" type="checkbox">同意协议</label>
  <label><input id="ads" type="checkbox" checked>接收通知</label>
  <fieldset><legend>性别</legend>
    <label><input type="radio" name="sex" value="m">男</label>
    <label><input type="radio" name="sex" value="f">女</label>
  </fieldset>
</form>`;

async function withPage<T>(html: string, fn: (page: Page) => Promise<T>): Promise<T> {
  const browser: Browser = await chromium.launch({ headless: true, channel: 'chrome' });
  try {
    const page = await browser.newPage({ viewport: { width: 1280, height: 960 } });
    await page.setContent(html);
    return await fn(page);
  } finally {
    await browser.close();
  }
}

const lines = parseFormFillInstruction('批量填写：输入[姓名]=张三；输入[手机号]=13800138000；输入[邮箱]=test@example.com；输入[昵称]=小张；输入[所属部门]=测试部；选择[用户类型]=企业用户；勾选[协议]；取消勾选[通知]；单选[性别]=女');

describe('runFormFill（真实 Chrome）', () => {
  it(
    '场景一/二/三：输入框、原生 select、复选框、单选框全部填写成功并逐项校验',
    async () => withPage(FORM_HTML, async (page) => {
      const result = await runFormFill(page, lines);
      expect(result.pending).toEqual([]);
      expect(fields(result.filled)).toEqual(['姓名', '手机号', '邮箱', '昵称', '所属部门', '用户类型', '协议', '通知', '性别']);
      expect(await page.locator('#name').inputValue()).toBe('张三');
      expect(await page.locator('#phone').inputValue()).toBe('13800138000');
      expect(await page.locator('#email').inputValue()).toBe('test@example.com');
      expect(await page.locator('#nick').inputValue()).toBe('小张');
      expect(await page.locator('#dept').inputValue()).toBe('测试部');
      expect(await page.locator('#utype').inputValue()).toBe('ent');
      expect(await page.locator('#agree').isChecked()).toBe(true);
      expect(await page.locator('#ads').isChecked()).toBe(false);
      expect(await page.locator('input[name=sex][value=f]').isChecked()).toBe(true);
      // 临时标记执行后清理干净
      expect(await page.locator('[data-stp-ff]').count()).toBe(0);
      expect(result.durationMs).toBeGreaterThanOrEqual(0);
    }),
    60_000,
  );

  it(
    '场景四：一个字段对上多个控件 → 不填，待确认并列出候选',
    async () => withPage('<input id="a" placeholder="所属机构"><input id="b" placeholder="所属机构">', async (page) => {
      const result = await runFormFill(page, [{ type: 'input', field: '所属机构', value: 'X' }]);
      expect(result.filled).toEqual([]);
      expect(result.pending).toEqual([{ type: 'input', field: '所属机构', value: 'X', reason: 'ambiguous', candidates: ['所属机构', '所属机构'] }]);
      expect(await page.locator('#a').inputValue()).toBe('');
      expect(await page.locator('#b').inputValue()).toBe('');
    }),
    60_000,
  );

  it(
    '控件找不到 / 被禁用 / 选项不存在 → 待确认',
    async () => withPage('<input id="d" placeholder="备注" disabled><select id="s"><option value="">请选择</option><option value="a">启用</option></select>', async (page) => {
      const result = await runFormFill(page, [
        { type: 'input', field: '备注', value: 'x' },
        { type: 'input', field: '年龄', value: '18' },
        { type: 'select', field: '状态', value: '停用' },
        { type: 'input', field: '', value: 'x' },
        { type: 'radio', field: '性别', value: '' },
      ]);
      expect(result.pending.map(p => [p.field, p.reason])).toEqual([
        ['备注', 'not_interactive'], ['年龄', 'not_found'], ['状态', 'not_found'], ['', 'value_not_found'], ['性别', 'value_not_found'],
      ]);
      expect(await page.locator('#d').isDisabled()).toBe(true);
      expect(await page.locator('[data-stp-ff]').count()).toBe(0);
    }),
    60_000,
  );

  it(
    'select 的选项不存在 → 列出真实选项供确认',
    async () => withPage('<label for="s">状态</label><select id="s"><option value="">请选择</option><option value="a">启用</option><option value="b">停用</option></select>', async (page) => {
      const result = await runFormFill(page, [{ type: 'select', field: '状态', value: '冻结' }]);
      expect(result.filled).toEqual([]);
      expect(result.pending).toEqual([{ type: 'select', field: '状态', value: '冻结', reason: 'value_not_found', candidates: ['请选择', '启用', '停用'] }]);
      expect(await page.locator('#s').inputValue()).toBe('');
    }),
    60_000,
  );

  it(
    '先填完所有唯一匹配的字段，再统一报告待确认项',
    async () => withPage(FORM_HTML + '<input placeholder="所属机构A"><input placeholder="所属机构B">', async (page) => {
      const result = await runFormFill(page, [
        { type: 'input', field: '姓名', value: '李四' },
        { type: 'input', field: '机构', value: '不能随便填' },
        { type: 'select', field: '用户类型', value: '个人用户' },
      ]);
      expect(result.filled.map(f => [f.field, f.value, f.matchedBy])).toEqual([['姓名', '李四', 'exact'], ['用户类型', '个人用户', 'exact']]);
      expect(result.pending).toEqual([{ type: 'input', field: '机构', value: '不能随便填', reason: 'ambiguous', candidates: ['所属机构A', '所属机构B'] }]);
      expect(await page.locator('#name').inputValue()).toBe('李四');
      expect(await page.locator('#utype').inputValue()).toBe('personal');
      expect(await page.locator('input[placeholder="所属机构A"]').inputValue()).toBe('');
      const failure = describeFormFillFailure(result);
      expect(failure).toContain('已填写 2 个字段');
      expect(failure).toContain('输入[机构]=不能随便填：匹配到多个控件');
    }),
    60_000,
  );

  it(
    '场景五：控件和选项异步渲染 → 等待后完成',
    async () => withPage(`<div class="form-item"><label for="region">所属地区</label><span id="slot"></span></div>
      <script>
        setTimeout(function () {
          var s = document.createElement('select'); s.id = 'region';
          document.getElementById('slot').appendChild(s);
          setTimeout(function () {
            ['上海', '北京'].forEach(function (t, i) { var o = document.createElement('option'); o.value = 'r' + i; o.textContent = t; s.appendChild(o); });
          }, 800);
        }, 800);
      </script>`, async (page) => {
      const result = await runFormFill(page, [{ type: 'select', field: '所属地区', value: '上海' }]);
      expect(result.pending).toEqual([]);
      expect(result.filled).toHaveLength(1);
      expect(await page.locator('#region').inputValue()).toBe('r0');
    }),
    60_000,
  );

  it(
    '场景六：受控输入框走真实输入事件，框架状态同步、blur 触发，并按页面实际状态校验',
    async () => withPage(`<input id="ctrl" data-field="ctrl"><input id="upper" data-field="upper"><span id="mirror"></span><span id="events"></span>
      <script>
        var state = ''; var c = document.getElementById('ctrl');
        c.addEventListener('input', function () { state = c.value; document.getElementById('mirror').textContent = state; });
        c.addEventListener('blur', function () { document.getElementById('events').textContent += 'blur;'; });
        var u = document.getElementById('upper');
        u.addEventListener('input', function () { u.value = u.value.toUpperCase(); });
      </script>`, async (page) => {
      // 对照：直接改 DOM value 不会触发框架监听的 input 事件
      await page.evaluate(() => { (document.getElementById('ctrl') as HTMLInputElement).value = '直接赋值'; });
      expect(await page.locator('#mirror').textContent()).toBe('');

      const result = await runFormFill(page, [
        { type: 'input', field: 'ctrl', value: '张三' },
        { type: 'input', field: 'upper', value: 'abc' },
      ]);
      expect(result.filled).toEqual([{ type: 'input', field: 'ctrl', value: '张三', matchedBy: 'exact' }]);
      // 直接改 DOM value 留下的值被真实输入覆盖，框架状态跟着同步
      expect(await page.locator('#mirror').textContent()).toBe('张三');
      expect(await page.locator('#events').textContent()).toContain('blur');
      // 页面把值格式化成了大写：不能认定填写成功
      expect(result.pending).toHaveLength(1);
      expect(result.pending[0]).toMatchObject({ field: 'upper', reason: 'action_failed' });
      expect(result.pending[0].detail).toContain('ABC');
    }),
    60_000,
  );

  it(
    '组件库复选框 / 单选框：原生 input 缩成 0 尺寸时点外层 label，已勾选的不重复点击',
    async () => withPage(`<label class="el-checkbox"><input id="hide" type="checkbox" style="width:0;height:0;opacity:0;position:absolute"><span>同意协议</span></label>
      <label class="el-checkbox"><input id="hide2" type="checkbox" checked style="width:0;height:0;opacity:0;position:absolute"><span>接收通知</span></label>
      <div class="el-form-item"><label class="el-form-item__label">性别</label><div class="el-form-item__content">
        <label class="el-radio"><input type="radio" name="g" value="m" style="width:0;height:0;opacity:0;position:absolute"><span class="el-radio__label">男</span></label>
        <label class="el-radio"><input type="radio" name="g" value="f" style="width:0;height:0;opacity:0;position:absolute"><span class="el-radio__label">女</span></label>
      </div></div>`, async (page) => {
      const result = await runFormFill(page, [
        { type: 'check', field: '同意协议', value: '' },
        { type: 'uncheck', field: '接收通知', value: '' },
        { type: 'radio', field: '性别', value: '女' },
        { type: 'check', field: '同意协议', value: '' },
      ]);
      expect(result.pending).toEqual([]);
      expect(await page.locator('#hide').isChecked()).toBe(true);
      expect(await page.locator('#hide2').isChecked()).toBe(false);
      expect(await page.locator('input[name=g][value=f]').isChecked()).toBe(true);
      expect(await page.locator('input[name=g][value=m]').isChecked()).toBe(false);
    }),
    60_000,
  );
});

// ── YamlRunner 接入 ───────────────────────────────────────────────

describe('审查修复：校验与识别的漏洞', () => {
  it('取值里出现另一个动作（逗号分隔的多个字段）→ 三端都不接受，提示用「；」分隔', () => {
    expect(() => parseFormFillInstruction('批量填写：输入[姓名]=张三,输入[手机号]=138')).toThrow(/；/);
    expect(() => parseFormFillInstruction('批量填写：输入[姓名]=张三，勾选[协议]')).toThrow(/；/);
    // 取值里只是含有动作词、但没有方括号的，照常当作取值
    expect(parseFormFillInstruction('批量填写：输入[备注]=请选择输入方式')[0].value).toBe('请选择输入方式');
  });

  it('引擎也认带【动态】/[动态] 前缀的批量填写行，与后端、前端一致', () => {
    expect(isFormFillInstruction('【动态】批量填写：勾选[协议]')).toBe(true);
    expect(isFormFillInstruction('[动态] 批量填写：勾选[协议]')).toBe(true);
    expect(parseFormFillInstruction('【动态】批量填写：输入[验证码]=1234')).toEqual([{ type: 'input', field: '验证码', value: '1234' }]);
  });

  it('select 选项：按 value 也能唯一匹配；选项文字重复 → ambiguous', () => {
    const options = [
      { index: 0, text: '请选择', value: '', disabled: false },
      { index: 1, text: '企业用户', value: 'ent', disabled: false },
      { index: 2, text: '是', value: 'y1', disabled: false },
      { index: 3, text: '是', value: 'y2', disabled: false },
    ];
    expect(pickOption(options, 'ent')).toEqual({ index: 1, matchedBy: 'exact' });
    expect(pickOption(options, '是')).toEqual({ ambiguous: true });
  });

  it(
    '取消勾选后读不到控件状态 → 不算成功（action_failed），不能把"读不到"当成"未勾选"',
    async () => withPage('<label><input id="c" type="checkbox" checked onclick="this.removeAttribute(\'data-stp-ff\')">通知</label>', async (page) => {
      const result = await runFormFill(page, [{ type: 'uncheck', field: '通知', value: '' }]);
      expect(result.filled).toEqual([]);
      expect(result.pending).toEqual([{ type: 'uncheck', field: '通知', value: '', reason: 'action_failed', candidates: [], detail: '操作后无法读取控件的实际状态' }]);
    }),
    60_000,
  );

  it(
    '只读输入框、禁用的 fieldset → not_interactive，不去 fill',
    async () => withPage('<input id="ro" placeholder="备注" readonly><fieldset disabled><input placeholder="签章"></fieldset>', async (page) => {
      const result = await runFormFill(page, [{ type: 'input', field: '备注', value: 'x' }, { type: 'input', field: '签章', value: 'x' }]);
      expect(result.pending.map(p => [p.field, p.reason])).toEqual([['备注', 'not_interactive'], ['签章', 'not_interactive']]);
      expect(await page.locator('#ro').inputValue()).toBe('');
    }),
    30_000,
  );

  it(
    '原生 input 不接收点击事件（pointer-events:none）的复选框 → 点外层 label',
    async () => withPage('<label><input id="pe" type="checkbox" style="pointer-events:none">同意协议</label>', async (page) => {
      const result = await runFormFill(page, [{ type: 'check', field: '同意协议', value: '' }]);
      expect(result.pending).toEqual([]);
      expect(await page.locator('#pe').isChecked()).toBe(true);
    }),
    30_000,
  );

  it(
    '表格同一行有多个字段：每个控件只认文档顺序上离自己最近的那个标签',
    async () => withPage('<table><tr><th>开始日期</th><td><input id="s"></td><th>结束日期</th><td><input id="e"></td></tr></table>', async (page) => {
      const result = await runFormFill(page, [{ type: 'input', field: '开始日期', value: '2024-01-01' }, { type: 'input', field: '结束日期', value: '2024-12-31' }]);
      expect(result.pending).toEqual([]);
      expect(await page.locator('#s').inputValue()).toBe('2024-01-01');
      expect(await page.locator('#e').inputValue()).toBe('2024-12-31');
    }),
    30_000,
  );

  it(
    '数字输入框：页面把取值规范化（1e3 → 1000）时不算失败；没填上仍算失败',
    async () => withPage('<input id="n" placeholder="数量" type="number">', async (page) => {
      const ok = await runFormFill(page, [{ type: 'input', field: '数量', value: '1e3' }]);
      expect(ok.filled.map(f => f.field)).toEqual(['数量']);
      const bad = await runFormFill(page, [{ type: 'input', field: '数量', value: 'abc' }]);
      expect(bad.pending.map(p => p.reason)).toEqual(['action_failed']);
    }),
    30_000,
  );
});

describe('YamlRunner 接入 formFill', () => {
  const runner = new YamlRunner() as any;
  const bus = () => ({ emit: vi.fn() });

  it('自定义步骤识别：formFill 与文件步骤一样按自定义步骤处理', () => {
    expect(runner.isCustomStep({ formFill: [{ type: 'input', field: '姓名', value: '张三' }] })).toBe(true);
    expect(runner.isCustomStep({ uploadFile: '附件' })).toBe(true);
    expect(runner.isCustomStep({ aiTap: '保存' })).toBe(false);
    expect(runner.isCustomStep('aiTap: 保存')).toBe(false);
  });

  it(
    'YAML 模式：formFill 两侧的普通步骤各自成段交给 runYaml，formFill 在当前页面执行',
    async () => withPage(FORM_HTML, async (page) => {
      const agent = { runYaml: vi.fn(async () => ({ result: [{ name: '表单', status: 'passed', steps: [] }] })) };
      const progress = bus();
      const rawDoc = { tasks: [{ name: '表单', flow: [
        { aiTap: '新增' },
        { formFill: [{ type: 'input', field: '姓名', value: '张三' }, { type: 'select', field: '用户类型', value: '企业用户' }] },
        { aiInput: '备注', locate: '备注框' },
      ] }] } as unknown as YamlDoc;
      await runner.runTasksWithCustomSteps(agent, page, rawDoc, 'e1', progress);
      expect(agent.runYaml).toHaveBeenCalledTimes(2);
      const dumps = agent.runYaml.mock.calls.map((c: any[]) => String(c[0]));
      expect(dumps[0]).toContain('aiTap');
      expect(dumps[0]).not.toContain('formFill');
      expect(dumps[1]).toContain('aiInput');
      expect(dumps[1]).not.toContain('formFill');
      expect(await page.locator('#name').inputValue()).toBe('张三');
      expect(await page.locator('#utype').inputValue()).toBe('ent');
      expect(progress.emit).toHaveBeenCalledWith('e1', expect.objectContaining({ subTask: expect.stringContaining('已填写 2 个字段') }));
    }),
    60_000,
  );

  it(
    'YAML 模式：有待确认字段且 Midscene 视觉操作也失败时抛错，错误信息列出已填写项和待确认项',
    async () => withPage(FORM_HTML, async (page) => {
      const agent = { aiAct: vi.fn(async () => { throw new Error('找不到该输入框'); }) };
      await expect(runner.executeYamlFileStep(page, agent as any, {
        formFill: [{ type: 'input', field: '姓名', value: '张三' }, { type: 'input', field: '不存在的字段', value: 'x' }],
      }, bus(), 'e1', {})).rejects.toThrow(/已填写 1 个字段（输入\[姓名\]）.*输入\[不存在的字段\]=x：.*Midscene 视觉操作失败/s);
      expect(await page.locator('#name').inputValue()).toBe('张三');
      // 页面上匹配不到的字段改由 Midscene 视觉操作，指令里带上字段名和取值
      expect(agent.aiAct).toHaveBeenCalledTimes(1);
      expect(agent.aiAct).toHaveBeenCalledWith('在「不存在的字段」输入框中输入「x」');
    }),
    60_000,
  );

  it(
    'YAML 模式：页面上匹配不到的字段由 Midscene 视觉操作完成后，这一步不算失败',
    async () => withPage(FORM_HTML, async (page) => {
      const agent = { aiAct: vi.fn(async () => {}) };
      const progress = bus();
      await runner.executeYamlFileStep(page, agent as any, {
        formFill: [{ type: 'input', field: '姓名', value: '张三' }, { type: 'select', field: '客户类型', value: '企业客户' }],
      }, progress, 'e1', {});
      expect(await page.locator('#name').inputValue()).toBe('张三');
      expect(agent.aiAct).toHaveBeenCalledTimes(1);
      expect(agent.aiAct).toHaveBeenCalledWith('在「客户类型」下拉框中选择「企业客户」');
      expect(progress.emit).toHaveBeenCalledWith('e1', expect.objectContaining({ subTask: expect.stringContaining('客户类型') }));
    }),
    60_000,
  );

  it(
    'NLP 模式：按"批量填写："识别行级步骤；其它行返回 false 交给 AI',
    async () => withPage(FORM_HTML, async (page) => {
      const agent = { aiAct: vi.fn(async () => { throw new Error('找不到'); }) };
      expect(await runner.tryFormFillLine(page, agent as any, '批量填写：输入[姓名]=张三；勾选[协议]', bus(), 'e1')).toBe(true);
      expect(await page.locator('#name').inputValue()).toBe('张三');
      expect(await page.locator('#agree').isChecked()).toBe(true);
      expect(await runner.tryFormFillLine(page, agent as any, '输入姓名张三', bus(), 'e1')).toBe(false);
      expect(agent.aiAct).not.toHaveBeenCalled();
      await expect(runner.tryFormFillLine(page, agent as any, '批量填写：输入[没有这个]=1', bus(), 'e1')).rejects.toThrow(/需要确认/);
    }),
    60_000,
  );
});
