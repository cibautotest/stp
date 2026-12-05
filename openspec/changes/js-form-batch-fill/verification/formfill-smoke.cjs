// formFill 冒烟：直连执行引擎 /execute/async，在探针服务托管的表单页上执行批量填写，
// 页面脚本把表单实际状态回调到同一探针服务，作为"页面真的填上了"的证据。
// 用法（在仓库根目录）：node openspec/changes/js-form-batch-fill/verification/formfill-smoke.cjs [engineBaseUrl]
// 注意：要验证的是**已加载新代码**的引擎（dev 模式 tsx watch 会热加载；node dist/index.js 模式需先 npm run build 再重启）。
// 冒烟不消耗模型额度：formFill 行命中后不再调用 agent.aiAct。
const http = require('http');

const ENGINE = process.argv[2] || 'http://localhost:3011';
const PROBE_PORT = 3012;
const hits = [];
const html = `<!doctype html><html><body><form>
  <div class="form-item"><label for="name">姓名</label><input id="name" type="text"></div>
  <div class="form-item"><label for="phone">手机号</label><input id="phone" type="text"></div>
  <div class="form-item"><label for="utype">用户类型</label>
    <select id="utype"><option value="">请选择</option><option value="ent">企业用户</option><option value="personal">个人用户</option></select></div>
  <label><input id="agree" type="checkbox">同意协议</label>
  <fieldset><legend>性别</legend>
    <label><input type="radio" name="sex" value="m">男</label>
    <label><input type="radio" name="sex" value="f">女</label>
  </fieldset>
</form><script>
var last = null;
function state() {
  var g = function (id) { return document.getElementById(id); };
  var sex = document.querySelector('input[name=sex]:checked');
  return [g('name').value, g('phone').value, g('utype').value, g('agree').checked, sex ? sex.value : ''].join('|');
}
function send() {
  var s = state();
  if (s !== last) { last = s; fetch('/probe?state=' + encodeURIComponent(s)).catch(function () {}); }
}
// 控件一变就立刻上报（不依赖轮询），避免浏览器关闭前的最后一次变化漏报
document.addEventListener('input', send, true);
document.addEventListener('change', send, true);
send();
setInterval(send, 200);
</script></body></html>`;
const probe = http.createServer((req, res) => {
  const url = req.url.split('?')[0];
  if (url === '/probe') {
    const state = new URL(req.url, 'http://x').searchParams.get('state');
    if (!hits.length || hits[hits.length - 1] !== state) hits.push(state);
    res.end('ok');
    return;
  }
  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.end(html);
});
const targetUrl = `http://localhost:${PROBE_PORT}/form`;

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function run(label, body) {
  const before = hits.length;
  const res = await fetch(`${ENGINE}/execute/async`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  });
  const accepted = await res.json();
  const id = accepted.executionId || accepted.id || body.id;
  let status = null;
  for (let i = 0; i < 150; i++) {
    await sleep(1000);
    const r = await fetch(`${ENGINE}/execute/${encodeURIComponent(id)}/status`);
    if (r.status !== 200) continue;
    status = await r.json();
    if (['completed', 'failed', 'cancelled'].includes(status.status)) break;
  }
  await sleep(600);
  console.log(`\n=== ${label} ===`);
  console.log('http', res.status, JSON.stringify(accepted).slice(0, 200));
  console.log('status', JSON.stringify(status).slice(0, 1500));
  console.log('page states', JSON.stringify(hits.slice(before)));
  return { status, states: hits.slice(before) };
}

(async () => {
  probe.listen(PROBE_PORT);
  await sleep(500);
  const base = { name: 'formFill smoke', headless: true, timeout: 120000, targetUrl, loginMethod: { id: 'none', type: 'none' } };
  try {
    await run('A NLP 模式：五类字段一次填完', { ...base, id: 'smoke-ff-a', executionMode: 'NLP',
      nlp: '批量填写：输入[姓名]=张三；输入[手机号]=13800138000；选择[用户类型]=企业用户；勾选[协议]；单选[性别]=女' });
    await run('B NLP 模式：有待确认字段 → 失败并列出已填 / 待确认', { ...base, id: 'smoke-ff-b', executionMode: 'NLP',
      nlp: '批量填写：输入[姓名]=张三；输入[不存在的字段]=x' });
    await run('C NLP 多行：每行一个批量填写', { ...base, id: 'smoke-ff-c', executionMode: 'NLP',
      nlp: '批量填写：输入[姓名]=张三；勾选[协议]\n批量填写：选择[用户类型]=个人用户' });
    await run('D YAML 模式：formFill 自定义步骤与普通步骤分段执行', { ...base, id: 'smoke-ff-d', executionMode: 'YAML',
      nlp: '批量填写：输入[姓名]=张三',
      yamlScript: ['tasks:', '  - name: 表单', '    flow:',
        '      - formFill:', '          - { type: input, field: 姓名, value: 张三 }',
        '          - { type: input, field: 手机号, value: 13800138000 }',
        '          - { type: select, field: 用户类型, value: 企业用户 }',
        '          - { type: radio, field: 性别, value: 女 }', '      - sleep: 1'].join('\n') });
  } finally {
    probe.close();
  }
})().catch((e) => { console.error('SMOKE ERROR', e); process.exit(1); });
