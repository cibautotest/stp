// 端到端验收脚本（execution-entry-unify）：真实浏览器 + 真实后端；执行请求被拦截（不触发真实大模型执行）
// 前置：Eureka / platform-service(8081) / gateway(8080) / 前端(3000) 已启动
// 运行：node openspec/changes/execution-entry-unify/verification/e2e-browser.cjs
const { chromium } = require('C:/Users/JakeTang/stp/stp_20261130/stp/execute-service/node_modules/playwright')
const fs = require('fs')
const path = require('path')

const OUT = path.join(__dirname, 'screenshots')
fs.mkdirSync(OUT, { recursive: true })
const API = 'http://localhost:8081/api/platform'
const WEB = 'http://localhost:3000'
const PA = '2128679162344361986'
const DIR = '2128679216568324097'
const ENV = '2128679752118030338'
const TAG = '__tmp_eu_' + Date.now().toString().slice(-6)

const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok, detail }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' | ' + detail : ''}`) }

let token = ''
const api = async (method, p, body) => {
  const r = await fetch(API + p, { method, headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) })
  const text = await r.text()
  let json = null
  try { json = text ? JSON.parse(text) : null } catch { json = text }
  return { status: r.status, json }
}
const shot = async (page, name) => { await page.waitForTimeout(600); await page.screenshot({ path: path.join(OUT, name + '.png') }) }
const confirmDialog = (page) => page.locator('.el-dialog:visible').filter({ hasText: '执行确认' })
const rowOf = (page, name) => page.locator('.el-table__row').filter({ hasText: name })
const modeGroup = (page) => confirmDialog(page).locator('.ec-main.el-radio-group').first()
const activeRadio = async (group) => (await group.locator('.el-radio-button.is-active').innerText()).trim()
const messages = async (page) => (await page.locator('.el-message').allInnerTexts())

// 清理本项目内所有残留的临时用例 / 临时登录账户（含上次中断遗留的）
// sit 环境在脚本开始前的默认账户：脚本中途修改过（创建页新建账号会写入环境）时，清理阶段还原
let ENV_DEFAULT_BEFORE
const cleanupLeftovers = async () => {
  // 先还原环境：环境还引用着临时账户时不能删除该账户
  const envs = (await api('GET', '/environments?projectId=' + PA)).json || []
  const env = envs.find(e => e.id === ENV)
  if (env && ENV_DEFAULT_BEFORE !== undefined && (env.defaultLoginMethodId || '') !== ENV_DEFAULT_BEFORE) {
    await api('PUT', '/environments/' + ENV, { projectId: PA, name: env.name, baseUrl: env.baseUrl, defaultLoginMethodId: ENV_DEFAULT_BEFORE })
  }
  const cases = (await api('GET', '/cases?projectId=' + PA)).json || []
  for (const c of cases) if ((c.name || '').startsWith('__tmp_eu_')) await api('DELETE', '/cases/' + c.id)
  const lms = (await api('GET', '/login-methods?projectId=' + PA)).json || []
  for (const m of lms) if ((m.name || '').startsWith('__tmp_eu_') || (m.username || '').startsWith('__tmp_eu_')) await api('DELETE', '/login-methods/' + m.id)
}

;(async () => {
  token = (await api('POST', '/auth/login', { username: 'sysadmin', password: 'admin123' })).json.token
  if (!token) throw new Error('login failed')
  await cleanupLeftovers()
  const YAML = 'web:\n  url: https://yaml.example.com/home\ntasks:\n  - name: 查询\n    flow:\n      - aiTap: 菜单\n'
  // 免登录用例带一个未定义占位符 ${foo}：用于覆盖弹窗的"参数"区
  const NLP_PARAM = '打开首页\n输入 ${foo}\n断言标题存在'
  const mk = async (suffix, extra) => {
    const r = await api('POST', '/cases', Object.assign({ projectId: PA, directoryId: DIR, name: TAG + suffix, nlp: NLP_PARAM, nlpOptimized: true, yamlFlow: YAML, environmentId: ENV }, extra || {}))
    if (!r.json || !r.json.id) throw new Error('create case failed ' + r.status + ' ' + JSON.stringify(r.json))
    return r.json.id
  }
  const created = []
  let browser = null
  try {
    const CASE_FREE = await mk('free')
    created.push(CASE_FREE)
    const lm = await api('POST', '/login-methods', { projectId: PA, name: TAG + '_login', type: 'local', loginUrl: 'https://sso.example.com/login', username: TAG, password: 'x' })
    const LM = lm.json.id
    const envs = (await api('GET', '/environments?projectId=' + PA)).json || []
    const envSit = envs.find(e => e.id === ENV)
    const ENV_URL = (envSit && envSit.baseUrl) || ''
    ENV_DEFAULT_BEFORE = (envSit && envSit.defaultLoginMethodId) || ''
    const CASE_LOGIN = await mk('login', { loginMethodId: LM })
    created.push(CASE_LOGIN)
    const CASE_CACHED = await mk('cache')
    created.push(CASE_CACHED)
    await api('PUT', '/cases/' + CASE_CACHED, { cacheContent: 'tasks:\n  - name: 查询\n    cache: [0, 0, 100, 100]\n' })
    console.log('cases', CASE_FREE, CASE_LOGIN, CASE_CACHED)

    browser = await chromium.launch({ channel: 'chrome', headless: true })
    const ctx = await browser.newContext({ viewport: { width: 1600, height: 900 } })
    await ctx.request.post(WEB + '/api/platform/auth/login', { data: { username: 'sysadmin', password: 'admin123' } })
    // 执行请求不真正下发（避免触发大模型），只记录请求体
    const execBodies = {}
    await ctx.route('**/execute/cases/**', route => {
      const req = route.request()
      const id = req.url().split('/execute/cases/')[1].split('?')[0]
      execBodies[id] = req.postDataJSON()
      route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ caseId: id, executionId: 'e2e-fake-' + Date.now() }) })
    })
    const page = await ctx.newPage()
    await page.addInitScript(id => localStorage.setItem('currentProjectId', id), PA)

    // ── 1. 列表页：单一执行入口 ──
    await page.goto(WEB + '/#/cases')
    const rowFree = rowOf(page, TAG + 'free')
    await rowFree.waitFor()
    const rowText = (await rowFree.innerText()).replace(/\s+/g, ' ')
    check('1.1 列表操作列只有 执行 / 查看缓存 / 详情 / 删除（无 有头调试、确认执行）', /执行/.test(rowText) && !/有头调试|确认执行/.test(rowText), rowText)
    const execBtn = rowFree.getByRole('button', { name: '执行', exact: true })
    const cacheBtn = rowFree.getByRole('button', { name: '查看缓存' })
    check('1.2 执行与查看缓存都是 primary 链接按钮（可点击外观）', (await execBtn.getAttribute('class')).includes('el-button--primary') && (await cacheBtn.getAttribute('class')).includes('el-button--primary'))
    await execBtn.click()
    await confirmDialog(page).waitFor()
    const dlg = () => confirmDialog(page)
    const folded = !(await dlg().locator('.ec-row-run').isVisible()) && !(await dlg().locator('.ec-params').isVisible())
    check('1.2b 「高级」（定位精度、参数）默认折叠', folded)
    const folds = () => dlg().locator('.ec-fold')
    check('1.2c 折叠标题为「高级」，只有一个折叠入口', (await folds().count()) === 1 && (await folds().innerText()).includes('高级'))
    await folds().click()
    await page.locator('.ec-params').waitFor({ timeout: 8000 }).catch(() => {})
    const dlgText = (await confirmDialog(page).innerText()).replace(/\s+/g, ' ')
    check('1.3 弹窗包含 用例 / 执行环境 / 登录账户 / 参数 / 执行方式 / 浏览器', ['用例', '执行环境', '登录账户', '参数', '执行方式', '浏览器'].every(k => dlgText.includes(k)), dlgText.slice(0, 260))
    check('1.3b 弹窗显示用例绑定的环境名（sit）与参数 ${foo}', dlgText.includes('sit') && dlgText.includes('foo'), dlgText.slice(0, 260))
    check('1.4 执行方式三项：自然语言执行 / YAML 脚本执行 / 代码脚本执行', ['自然语言执行', 'YAML 脚本执行', '代码脚本执行'].every(k => dlgText.includes(k)))
    check('1.5 浏览器两项：有头 / 无头', /有头/.test(dlgText) && /无头/.test(dlgText))
    const caseRow = confirmDialog(page).locator('.ec-row-case')
    const runRow = confirmDialog(page).locator('.ec-row-run')
    check('1.3c 用例、执行环境与浏览器在同一行', (await caseRow.innerText()).includes(TAG + 'free') && (await caseRow.innerText()).includes('sit') && (await caseRow.innerText()).includes('有头'))
    check('1.5c 定位精度展开后：深度定位开关（默认开启）+ 重规划次数输入（默认留空），与浏览器不在同一行', (await runRow.innerText()).includes('深度定位') && (await runRow.innerText()).includes('重规划次数') && !(await runRow.innerText()).includes('有头') && (await runRow.locator('.el-switch').evaluate(e => e.classList.contains('is-checked'))) && (await runRow.locator('.el-input-number input').inputValue()) === '', (await runRow.innerText()).replace(/\s+/g, ' '))
    const tipCount = await confirmDialog(page).locator('.tip-icon').count()
    const hintsGone = !['环境在用例详情页', '留空 = 不覆盖', '会弹出浏览器窗口', '可提高准确率'].some(t => dlgText.includes(t))
    check(`1.5d 说明文字收进字段名旁的问号（${tipCount} 个），不再占用行`, tipCount >= 3 && hintsGone, 'tips=' + tipCount)
    check('1.6 默认执行方式 = 用例自身（NLP）', (await activeRadio(modeGroup(page))) === '自然语言执行', await activeRadio(modeGroup(page)))
    const codeRadio = confirmDialog(page).locator('.el-radio-button').filter({ hasText: '代码脚本执行' })
    check('1.7 无录制脚本 → 代码脚本执行禁用并给出原因', (await codeRadio.getAttribute('class')).includes('is-disabled') && /录制脚本/.test(dlgText))
    check('1.8 默认不显示"设为该用例的默认执行方式"', !(await page.locator('.ec-remember-mode').count()))
    await shot(page, '01-list-confirm-default')

    // 列表页登录账户栏：免登录用例默认"不登录"，候选含临时账户
    await page.locator('.el-select.ec-login').click()
    await page.waitForTimeout(400)
    const opts = (await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').allInnerTexts()).map(t => t.replace(/\s+/g, ' ').trim())
    check('1.9 列表页弹窗登录账户候选：不登录 + 项目账户', opts[0].includes('不登录') && opts.some(o => o.includes(TAG)), opts.join(' ; '))
    await page.keyboard.press('Escape')

    // 选 YAML + 有头，不勾设为默认
    await confirmDialog(page).locator('.el-radio-button').filter({ hasText: 'YAML 脚本执行' }).click()
    await page.locator('.ec-remember-mode').waitFor()
    check('1.10 改了执行方式后出现"设为该用例的默认执行方式"且默认不勾', !(await page.locator('.ec-remember-mode .el-checkbox').evaluate(e => e.classList.contains('is-checked'))))
    await confirmDialog(page).locator('.el-radio-button').filter({ hasText: '有头' }).click()
    // 深度定位默认开启（不再点开关）；重规划次数填 3
    await confirmDialog(page).locator('.ec-row-run .el-input-number input').fill('3')
    await shot(page, '02-list-confirm-yaml-headful')
    await confirmDialog(page).getByRole('button', { name: '确认执行' }).click()
    await page.waitForTimeout(1200)
    const b1 = execBodies[CASE_FREE]
    check('1.11 执行请求：executionMode=YAML、headless=false', b1 && b1.executionMode === 'YAML' && b1.headless === false, JSON.stringify(b1))
    check('1.11b 执行请求带上深度定位与重规划次数', b1 && b1.deepLocate === true && b1.replanningCycleLimit === 3, 'deepLocate=' + (b1 && b1.deepLocate) + ' replan=' + (b1 && b1.replanningCycleLimit))
    let c = (await api('GET', '/cases/' + CASE_FREE)).json
    check('1.12 不勾设为默认 → 用例 executionMode 仍为 NLP', c.executionMode === 'NLP', 'mode=' + c.executionMode)
    const logText = await page.locator('.run-log').innerText()
    check('1.13 运行日志终端标题为"运行日志"', logText.includes('运行日志') && !logText.includes('有头调试'))

    // 勾"设为默认"
    await page.waitForTimeout(2500)
    await rowFree.getByRole('button', { name: '执行', exact: true }).click()
    await confirmDialog(page).waitFor()
    await confirmDialog(page).locator('.el-radio-button').filter({ hasText: 'YAML 脚本执行' }).click()
    const putReq = page.waitForRequest(r => r.url().includes('/cases/' + CASE_FREE) && r.method() === 'PUT')
    await page.locator('.ec-remember-mode .el-checkbox').click()
    await confirmDialog(page).getByRole('button', { name: '确认执行' }).click()
    const putBody = (await putReq).postDataJSON()
    check('1.14 勾设为默认 → 写回用例 executionMode=YAML', putBody.executionMode === 'YAML', JSON.stringify(putBody))
    await page.waitForTimeout(1000)
    c = (await api('GET', '/cases/' + CASE_FREE)).json
    check('1.15 落库后用例 executionMode=YAML', c.executionMode === 'YAML', 'mode=' + c.executionMode)

    // 有登录账户的用例：列表页弹窗默认选中生效账户
    await page.waitForTimeout(1500)
    await rowOf(page, TAG + 'login').getByRole('button', { name: '执行', exact: true }).click()
    await confirmDialog(page).waitFor()
    await page.waitForTimeout(600)
    const sel = (await page.locator('.el-select.ec-login').innerText()).replace(/\s+/g, ' ')
    check('1.16 有登录账户的用例：弹窗默认选中该账户', sel.includes(TAG), sel)
    await page.locator('.el-dialog:visible').getByRole('button', { name: '取消' }).click()

    // ── 2. 列表页查看缓存 ──
    await rowOf(page, TAG + 'cache').getByRole('button', { name: '查看缓存' }).click()
    await page.locator('.cache-dialog:visible').waitFor({ timeout: 8000 })
    // 等骨架屏结束：出现缓存正文或空态
    await page.locator('.cache-dialog:visible .cache-body, .cache-dialog:visible .cache-empty').first().waitFor({ timeout: 8000 })
    const cacheText = await page.locator('.cache-dialog:visible').innerText()
    check('2.1 有缓存的用例：点击查看缓存打开弹窗并显示内容', cacheText.includes('基础缓存') && cacheText.includes('查询'), cacheText.replace(/\s+/g, ' ').slice(0, 200))
    await shot(page, '03-list-cache-dialog')
    await page.locator('.cache-dialog:visible').getByRole('button', { name: '关闭', exact: true }).click()
    await rowOf(page, TAG + 'login').getByRole('button', { name: '查看缓存' }).click()
    await page.locator('.el-message').filter({ hasText: '暂无缓存' }).first().waitFor({ timeout: 8000 }).catch(() => {})
    check('2.2 无缓存的用例：提示"该用例暂无缓存文件"', (await messages(page)).some(t => t.includes('暂无缓存')))

    // ── 3. 详情页 ──
    // 录制脚本：头部整行注释含示例写法 ${name}，代码里引用 ${query}
    await api('PUT', '/cases/' + CASE_FREE, { script: '//       脚本中的 ${name} 为用例参数占位符\nawait stp.fill(page, [], "${query}");' })
    await page.goto(WEB + '/#/detail/' + CASE_FREE)
    await page.getByRole('button', { name: '执行', exact: true }).first().waitFor()
    const opsText = (await page.locator('.meta-bar .ops').innerText()).replace(/\s+/g, ' ')
    check('3.1 详情页操作区：执行 / 替换预览 / 查看缓存 / 保存（无 有头调试、确认执行、执行方式下拉）', /执行/.test(opsText) && !/有头调试|确认执行/.test(opsText) && !(await page.locator('.mode-select').count()), opsText)
    // 环境为异步加载：等标签从"必填"变为"可选"
    await page.locator('.url-tag').filter({ hasText: '可选' }).first().waitFor({ timeout: 8000 }).catch(() => {})
    await page.waitForTimeout(800)
    const urlTagTexts = (await page.locator('.url-tag').allInnerTexts()).map(t => t.trim())
    const urlTagText = urlTagTexts.join(' | ')
    check('3.2 选了环境 + 免登录 → 测试地址标"可选"（不必填）', urlTagTexts.length > 0 && urlTagTexts.every(t => t.includes('可选')), 'tags=' + urlTagText + ' placeholder=' + (await page.locator('.url-input input').first().getAttribute('placeholder').catch(() => '')))
    await page.getByRole('button', { name: '保存', exact: true }).click()
    await page.locator('.el-message').filter({ hasText: '保存成功' }).first().waitFor({ timeout: 8000 }).catch(() => {})
    check('3.3 测试地址留空可保存', (await messages(page)).some(t => t.includes('保存成功')))
    await page.getByRole('button', { name: '执行', exact: true }).first().click()
    await confirmDialog(page).waitFor()
    await page.waitForTimeout(600)
    check('3.4 详情页弹窗：默认选中用例的执行方式（YAML）', (await activeRadio(modeGroup(page))) === 'YAML 脚本执行', await activeRadio(modeGroup(page)))
    // 「高级」默认折叠：展开后再核对参数
    await confirmDialog(page).locator('.ec-fold').click()
    const dText = (await confirmDialog(page).innerText()).replace(/\s+/g, ' ')
    check('3.5 详情页弹窗内容与列表页一致（环境 / 登录账户 / 执行方式 / 浏览器 / 参数）', ['执行环境', '登录账户', '执行方式', '浏览器', '参数'].every(k => dText.includes(k)))
    // 录制脚本头部注释里的示例写法 ${name} 不是用例参数：弹窗不应把它列为未解析占位符
    check('3.5b 录制脚本注释里的 ${name} 不出现在参数表（代码里的 ${query} 仍识别）', !dText.includes('${name}') && dText.includes('${query}'), dText.slice(dText.indexOf('参数'), dText.indexOf('参数') + 160))
    await confirmDialog(page).locator('.el-radio-button').filter({ hasText: '自然语言执行' }).click()
    await shot(page, '04-detail-confirm')
    await confirmDialog(page).getByRole('button', { name: '确认执行' }).click()
    await page.waitForTimeout(1200)
    const b2 = execBodies[CASE_FREE]
    check('3.6 执行请求按弹窗选择：executionMode=NLP（未勾设为默认）', b2 && b2.executionMode === 'NLP', JSON.stringify({ executionMode: b2 && b2.executionMode, headless: b2 && b2.headless }))
    check('3.6b 重新打开弹窗后调优项回到默认：深度定位开启、重规划次数不传', b2 && b2.deepLocate === true && b2.replanningCycleLimit === undefined, JSON.stringify({ deepLocate: b2 && b2.deepLocate, replan: b2 && b2.replanningCycleLimit }))
    c = (await api('GET', '/cases/' + CASE_FREE)).json
    check('3.7 未勾设为默认 → 用例 executionMode 仍为 YAML', c.executionMode === 'YAML', 'mode=' + c.executionMode)

    // 换登录账户：没有"后续都用这个账户"开关，选了别的账户直接写回用例
    await page.waitForTimeout(2500)
    await page.getByRole('button', { name: '执行', exact: true }).first().click()
    await confirmDialog(page).waitFor()
    await page.locator('.el-select.ec-login').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: TAG }).click()
    await page.waitForTimeout(500)
    check('3.8 详情页换登录账户后不再出现"后续都用这个账户"', !(await page.locator('.ec-remember').count()))
    const putLogin = page.waitForRequest(r => r.url().includes('/cases/' + CASE_FREE) && r.method() === 'PUT')
    await confirmDialog(page).getByRole('button', { name: '确认执行' }).click()
    const putLoginBody = (await putLogin).postDataJSON()
    check('3.9 选了别的账户 → 直接写回用例的登录账户', putLoginBody.loginMethodId === LM, JSON.stringify(putLoginBody))
    await page.waitForTimeout(1000)
    c = (await api('GET', '/cases/' + CASE_FREE)).json
    check('3.10 落库后用例绑定该登录账户', c.loginMethodId === LM, 'lm=' + c.loginMethodId)

    // 弹窗里直接新建登录账户：登录网址默认取环境地址，确认执行时保存并选用
    await page.waitForTimeout(2500)
    await page.getByRole('button', { name: '执行', exact: true }).first().click()
    await confirmDialog(page).waitFor()
    await page.locator('.el-select.ec-login').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '新建登录账户' }).click()
    const accountForm = confirmDialog(page).locator('.ec-new-account-form')
    await accountForm.waitFor()
    await page.waitForTimeout(400)
    const prefillUrl = await accountForm.locator('input[placeholder*="默认取执行环境的地址"]').inputValue()
    check('3.11 选「新建登录账户…」原地展开表单，登录网址默认为执行环境地址', prefillUrl.trim() === ENV_URL.trim(), 'loginUrl=' + prefillUrl + ' env=' + ENV_URL)
    await confirmDialog(page).getByRole('button', { name: '确认执行' }).click()
    await page.waitForTimeout(600)
    check('3.12 账号 / 密码未填 → 拦截并提示，弹窗不关', (await messages(page)).some(t => t.includes('账号和密码')) && (await confirmDialog(page).count()) === 1)
    await accountForm.locator('input[placeholder^="登录账号"]').fill(TAG + '_new')
    await accountForm.locator('input[placeholder="登录密码"]').fill('pw-' + TAG)
    await shot(page, '05-detail-new-account')
    const postAccount = page.waitForRequest(r => r.url().includes('/login-methods') && r.method() === 'POST')
    const putLogin2 = page.waitForRequest(r => r.url().includes('/cases/' + CASE_FREE) && r.method() === 'PUT')
    await confirmDialog(page).getByRole('button', { name: '确认执行' }).click()
    const postAccountBody = (await postAccount).postDataJSON()
    check('3.13 确认执行 → 保存新账户：登录网址取环境地址、默认 CAS 类型', postAccountBody.type === 'cas' && postAccountBody.loginUrl === ENV_URL.trim() && postAccountBody.username === TAG + '_new', JSON.stringify(postAccountBody))
    const putLoginBody2 = (await putLogin2).postDataJSON()
    check('3.14 新账户直接写回用例的登录账户', !!putLoginBody2.loginMethodId && putLoginBody2.loginMethodId !== LM, JSON.stringify(putLoginBody2))
    await page.waitForTimeout(1000)
    const newAccount = ((await api('GET', '/login-methods?projectId=' + PA)).json || []).find(m => m.username === TAG + '_new')
    c = (await api('GET', '/cases/' + CASE_FREE)).json
    check('3.15 落库：新账户已创建且用例绑定它', !!newAccount && c.loginMethodId === newAccount.id, 'lm=' + c.loginMethodId)
    const envAfterNew = ((await api('GET', '/environments?projectId=' + PA)).json || []).find(e => e.id === ENV)
    check('3.16 确认框里新建账户不改动环境的默认账户', (envAfterNew.defaultLoginMethodId || '') === (ENV_DEFAULT_BEFORE || ''), 'envDefault=' + envAfterNew.defaultLoginMethodId)

    // ── 4. 创建页：网址框显示规则 ──
    await page.goto(WEB + '/#/create')
    await page.waitForTimeout(1500)
    const urlLabel = page.locator('label.form-label').filter({ hasText: '目标网址' })
    await page.waitForTimeout(1500)
    check('4.1 无环境 + 免登录 → 显示目标网址（必填星号）', (await urlLabel.count()) === 1 && (await urlLabel.innerText()).includes('*'), 'count=' + (await urlLabel.count()))
    const envItem = page.locator('.form-item').filter({ hasText: '执行环境' })
    check('4.1b 执行环境的说明改为字段名旁的问号图标，不再显示整行提示文字', (await envItem.locator('.tip-icon').count()) === 1 && (await envItem.locator('.field-tip').count()) === 0)
    const envSelect = page.locator('.form-item').filter({ hasText: '执行环境' }).locator('.el-select').first()
    await envSelect.click()
    await page.waitForTimeout(400)
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: /^\s*sit\s*$/ }).click()
    await page.waitForTimeout(700)
    check('4.2 选择执行环境后 → 目标网址框隐藏（含"目标网址"解析预览）', (await urlLabel.count()) === 0 && (await page.locator('.collapse-item').filter({ hasText: '目标网址' }).count()) === 0 && (await page.locator('input[placeholder*="www.example.com"]').count()) === 0, 'labelCount=' + (await urlLabel.count()))
    const rowLabels = (await page.locator('.create-card .el-row').first().locator('.form-label').allInnerTexts()).map(t => t.replace(/[\s*]/g, ''))
    check('4.3 创建页首行三项同行：用例名称 / 所属目录 / 执行环境', rowLabels.join('/') === '用例名称/所属目录/执行环境', rowLabels.join('/'))
    // 已选环境下新建登录账号：登录网址默认取环境地址；保存后该环境还没有默认账户 → 把它设为默认账户
    await page.locator('.form-item').filter({ hasText: '登录账户' }).locator('.el-select').first().click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '新建登录账号' }).click()
    const createForm = page.locator('.login-new-form')
    await createForm.waitFor()
    await page.waitForTimeout(400)
    const prefillCreate = await createForm.locator('input[placeholder*="默认取执行环境的地址"]').inputValue()
    check('4.4 创建页新建登录账号：登录网址默认为所选执行环境的地址', prefillCreate.trim() === ENV_URL.trim(), 'loginUrl=' + prefillCreate + ' env=' + ENV_URL)
    await createForm.locator('input[placeholder^="登录账号"]').fill(TAG + '_envacct')
    await createForm.locator('input[placeholder="登录密码"]').fill('pw-' + TAG)
    const putEnv = (await Promise.all([
      page.waitForRequest(r => r.url().includes('/environments/' + ENV) && r.method() === 'PUT').catch(() => null),
      createForm.getByRole('button', { name: '确认保存' }).click(),
    ]))[0]
    const putEnvBody = putEnv ? putEnv.postDataJSON() : null
    check('4.5 保存新账户后 → 写入所选环境（环境原无默认账户 → 设为它的默认登录账户）', !!putEnvBody && !!putEnvBody.defaultLoginMethodId, JSON.stringify(putEnvBody))
    await page.waitForTimeout(1000)
    const envAfterCreate = ((await api('GET', '/environments?projectId=' + PA)).json || []).find(e => e.id === ENV)
    const envAccount = ((await api('GET', '/login-methods?projectId=' + PA)).json || []).find(m => m.username === TAG + '_envacct')
    check('4.6 落库：新账户存在，且为 sit 环境的默认登录账户', !!envAccount && envAfterCreate.defaultLoginMethodId === envAccount.id, 'envDefault=' + envAfterCreate.defaultLoginMethodId)
    await shot(page, '05-create-env-selected')

    // ── 5. 环境编辑：baseUrl 必填 ──
    await page.goto(WEB + '/#/project-settings')
    await page.waitForTimeout(1500)
    let envChecked = false
    await page.getByRole('tab', { name: '测试环境' }).click()
    await page.waitForTimeout(600)
    const newEnvBtn = page.getByRole('button', { name: '+ 新增' }).first()
    if (await newEnvBtn.count()) {
      await newEnvBtn.click()
      await page.waitForTimeout(600)
      const nameInput = page.locator('input[placeholder="如 SIT / UAT / 灰度"]')
      const baseInput = page.locator('input[placeholder*="必填，可在用例中用"]')
      if (await nameInput.count() && await baseInput.count()) {
        await nameInput.fill(TAG + '_env')
        await baseInput.fill('')
        await page.locator('.env-editor, .env-tabs').first().locator('xpath=ancestor::*[contains(@class,"env-")][1]').getByRole('button', { name: '保存', exact: true }).first().click().catch(async () => {
          await page.getByRole('button', { name: '保存', exact: true }).last().click()
        })
        await page.waitForTimeout(800)
        envChecked = (await messages(page)).some(t => t.includes('请填写环境地址 baseUrl'))
      }
    }
    const envNamesAfter = ((await api('GET', '/environments?projectId=' + PA)).json || []).map(e => e.name)
    check('5.1 环境编辑器 baseUrl 留空保存被拦截并提示，且不落库', envChecked && !envNamesAfter.some(n => n === TAG + '_env'), envChecked ? '' : '未触发拦截提示')
    await shot(page, '06-env-editor')
  } finally {
    if (browser) await browser.close().catch(() => {})
    await cleanupLeftovers()
    fs.writeFileSync(path.join(OUT, 'results.json'), JSON.stringify(results, null, 2))
  }
  const passed = results.filter(r => r.ok).length
  console.log('SUMMARY ' + passed + '/' + results.length)
  process.exit(passed === results.length ? 0 : 2)
})().catch(e => { console.error('E2E ERROR', e); process.exit(1) })
