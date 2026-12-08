// 临时验收脚本：执行时换账户 + AI 优化候选下拉（真实浏览器，AI 接口用模拟响应）
const { chromium } = require('C:/Users/JakeTang/stp/stp_20261130/stp/execute-service/node_modules/playwright')
const fs = require('fs')
const path = require('path')

const OUT = 'C:/Users/JakeTang/stp/stp_20261130/stp/logs/yan-shots'
fs.mkdirSync(OUT, { recursive: true })
const API = 'http://localhost:8081/api/platform'
const PA = '2128679162344361986'
const DIR = '2128679216568324097'
const ENV = '2128679752118030338'
const LM = { a1: '2128881068232654850', a2: '2128881068324929538', a3: '2128881068400427009' }
const CASE1 = '2128881342837932033'

const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok, detail }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' | ' + detail : ''}`) }

let token = ''
const api = async (method, p, body) => {
  const r = await fetch(API + p, { method, headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined })
  const text = await r.text()
  return { status: r.status, json: text ? JSON.parse(text) : null }
}

const shot = async (page, name) => { await page.waitForTimeout(700); return page.screenshot({ path: path.join(OUT, name + '.png') }) }
const visibleOptions = async (page) => page.locator('.el-select-dropdown:visible .el-select-dropdown__item').allInnerTexts()
const openConfirm = async (page) => {
  // execution-entry-unify：详情页顶部合并为单个「执行」按钮（exact 以区别弹窗内的「确认执行」）
  await page.getByRole('button', { name: '执行', exact: true }).first().click()
  await page.locator('.el-dialog:visible').filter({ hasText: '执行确认' }).waitFor()
  await page.locator('.el-select.ec-login').waitFor()
}

;(async () => {
  token = (await api('POST', '/auth/login', { username: 'sysadmin', password: 'admin123' })).json.token
  // 第二条验收用例：绑定 A1、没有目标网址
  let c2 = { id: '2128882566593232897' }
  await api('PUT', '/cases/' + c2.id, { loginMethodId: LM.a1 })
  const CASE2 = c2.id
  // 起点：用例 1 绑定 A1
  await api('PUT', '/cases/' + CASE1, { loginMethodId: LM.a1 })
  console.log('CASE2=' + CASE2)

  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 900 } })
  const page = await ctx.newPage()
  await ctx.request.post('http://localhost:3000/api/platform/auth/login', { data: { username: 'sysadmin', password: 'admin123' } })

  // ── A. 详情页确认执行：换账户 ──
  await page.goto('http://localhost:3000/#/detail/' + CASE1)
  await page.getByRole('button', { name: '执行', exact: true }).first().waitFor()
  await openConfirm(page)
  const selText = async () => (await page.locator('.el-select.ec-login').innerText()).replace(/\s+/g, ' ')
  await page.waitForTimeout(600)
  const selected0 = await selText()
  check('A1 弹窗默认选中当前生效账户（用例绑定 A1）', selected0.includes('yan-a1'), selected0)
  check('A1 未改账户时不显示"后续都用这个账户"', !(await page.locator('.ec-remember').count()))
  await shot(page, 'state-01-confirm-default')

  await page.locator('.el-select.ec-login').click()
  await page.waitForTimeout(400)
  const opts0 = (await visibleOptions(page)).map(t => t.replace(/\s+/g, ' ').trim())
  check('A2 候选顺序：不登录 + 本地 a1 + 本地 a2 + CAS a3（环境无默认账户 → 列出全部）',
    opts0.length === 4 && opts0[1].includes('yan-a1') && opts0[1].includes('用例绑定') && opts0[2].includes('yan-a2') && opts0[3].includes('yan-a3-cas'), opts0.join(' ; '))
  await shot(page, 'state-02-confirm-dropdown')
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: 'yan-a2' }).click()
  await page.locator('.ec-remember').waitFor()
  check('A2 改了账户后出现"后续都用这个账户"且默认不勾', !(await page.locator('.ec-remember .el-checkbox').evaluate(e => e.classList.contains('is-checked'))))
  await shot(page, 'state-03-confirm-changed')

  const execReq = page.waitForRequest(r => r.url().includes('/execute/cases/' + CASE1) && r.method() === 'POST')
  await page.locator('.el-dialog:visible').getByRole('button', { name: '确认执行' }).click()
  const req = await execReq
  const body = req.postDataJSON()
  check('A3 不勾记住 → 执行请求带临时账户 A2', body.loginMethodId === LM.a2, JSON.stringify({ loginMethodId: body.loginMethodId, params: body.params }))
  await page.waitForTimeout(1200)
  let c = (await api('GET', '/cases/' + CASE1)).json
  check('A3 不勾记住 → 用例绑定仍是 A1', c.loginMethodId === LM.a1, 'lm=' + c.loginMethodId)
  await shot(page, 'state-04-after-execute')

  // 勾"后续都用这个账户"
  await page.waitForTimeout(3000)
  await openConfirm(page)
  await page.waitForTimeout(600)
  await page.locator('.el-select.ec-login').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: 'yan-a2' }).click()
  await page.locator('.ec-remember .el-checkbox').click()
  const execReq2 = page.waitForRequest(r => r.url().includes('/execute/cases/' + CASE1) && r.method() === 'POST')
  const putReq = page.waitForRequest(r => r.url().includes('/cases/' + CASE1) && r.method() === 'PUT')
  await page.locator('.el-dialog:visible').getByRole('button', { name: '确认执行' }).click()
  const putBody = (await putReq).postDataJSON()
  check('A4 勾记住 → 先把 A2 写回用例绑定', putBody.loginMethodId === LM.a2, JSON.stringify({ loginMethodId: putBody.loginMethodId }))
  await execReq2
  await page.locator('.el-message').filter({ hasText: '已更新该用例的登录账户' }).first().waitFor({ timeout: 8000 }).catch(() => {})
  await page.waitForTimeout(1500)
  c = (await api('GET', '/cases/' + CASE1)).json
  check('A4 勾记住 → 落库后用例绑定变成 A2', c.loginMethodId === LM.a2, 'lm=' + c.loginMethodId)
  check('A4 详情页登录标识同步更新', (await page.locator('body').innerText()).includes('yan-a2'))
  await page.waitForTimeout(3000)

  await openConfirm(page)
  await page.waitForTimeout(600)
  const selected2 = await selText()
  check('A5 再次打开：默认是 A2，且不再提示记住', selected2.includes('yan-a2') && !(await page.locator('.ec-remember').count()), selected2)
  await page.locator('.el-select.ec-login').click()
  await page.waitForTimeout(300)
  const tags = await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: 'yan-a2' }).innerText()
  check('A5 A2 一项带"用例绑定"标记', tags.includes('用例绑定'), tags.replace(/\s+/g, ' '))
  await page.keyboard.press('Escape')
  await page.locator('.el-dialog:visible').getByRole('button', { name: '取消' }).click()

  // ── B. 不登录且没有目标网址 → 拦截 ──
  await page.goto('http://localhost:3000/#/detail/' + CASE2)
  await page.getByRole('button', { name: '执行', exact: true }).first().waitFor()
  await openConfirm(page)
  await page.waitForTimeout(600)
  check('B1 无网址 + 有账户 → 目标网址可留空，弹窗能打开', true)
  await page.locator('.el-select.ec-login').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '不登录' }).click()
  await page.locator('.el-dialog:visible').getByRole('button', { name: '确认执行' }).click()
  await page.locator('.el-message').filter({ hasText: '必须有目标网址' }).first().waitFor({ timeout: 5000 }).catch(() => {})
  await page.waitForTimeout(500)
  check('B2 选"不登录"且无网址 → 拦截并提示，弹窗不关', await page.locator('.el-dialog:visible').filter({ hasText: '执行确认' }).count() === 1)
  await shot(page, 'state-05-nologin-blocked')
  await page.locator('.el-dialog:visible').getByRole('button', { name: '取消' }).click()

  // ── C. 环境默认账户决定候选的登录类型 ──
  const envList = (await api('GET', '/environments?projectId=' + PA)).json
  const envBefore = Array.isArray(envList) ? envList.find(e => e.id === ENV) : null
  const envPut = await api('PUT', '/environments/' + ENV, { ...envBefore, defaultLoginMethodId: LM.a3 })
  const envAfter = (await api('GET', '/environments?projectId=' + PA)).json
  const envObj = Array.isArray(envAfter) ? envAfter.find(e => e.id === ENV) : null
  console.log('env put', envPut.status, 'default now', envObj && envObj.defaultLoginMethodId)
  await page.goto('http://localhost:3000/#/detail/' + CASE1)
  await page.getByRole('button', { name: '执行', exact: true }).first().waitFor()
  // 用例选 sit 环境并保存
  await page.locator('.env-row .el-select').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').first().click()
  await page.waitForTimeout(500)
  await openConfirm(page)
  await page.waitForTimeout(600)
  await page.locator('.el-select.ec-login').click()
  await page.waitForTimeout(400)
  const optsC = (await visibleOptions(page)).map(t => t.replace(/\s+/g, ' ').trim())
  if (envObj && envObj.defaultLoginMethodId === LM.a3) {
    check('C1 环境默认是 CAS → 候选只剩 CAS + 直绑的 A2', optsC.length === 3 && optsC[1].includes('yan-a3-cas') && optsC[1].includes('环境默认') && optsC[2].includes('yan-a2') && optsC[2].includes('用例绑定'), optsC.join(' ; '))
  } else {
    check('C1 环境默认账户写入失败，跳过', false, 'status ' + envPut.status)
  }
  await shot(page, 'state-06-confirm-env-type')
  await page.keyboard.press('Escape')
  await page.locator('.el-dialog:visible').getByRole('button', { name: '取消' }).click()

  // ── D. AI 优化：推测参数默认替换 + 点击下拉换候选 + 自定义（接口模拟，模型额度耗尽） ──
  const seg = (arr) => arr.map(s => s.p ? { type: 'parameter', text: '${' + s.p + '}', name: s.p } : { type: 'text', text: s })
  const mock = {
    mode: 'full', status: 'optimized',
    nlp: '打开 ${baseUrl}/order?no=1001\n在客户名称输入框输入${customer.name}\n点击查询按钮\n断言订单金额为${amount}元',
    steps: [
      { stepId: 1, sourceIndex: 1, sequence: 1, operationMethod: 'aiAct', operationType: 'other', target: '', instruction: '打开 ${baseUrl}/order?no=1001', dynamic: false, informationSource: 'explicit', confidence: 98, status: 'optimized', issues: [], parameters: ['baseUrl'], segments: seg([{ t: '打开 ' }, { p: 'baseUrl' }, { t: '/order?no=1001' }]) },
      { stepId: 2, sourceIndex: 2, sequence: 2, operationMethod: 'aiInput', operationType: 'input', target: '客户名称输入框', instruction: '在客户名称输入框输入${customer.name}', dynamic: false, informationSource: 'inferred', confidence: 72, status: 'needs_confirmation', issues: ['参数 ${customer.name} 是推测结果，点击可更换'], parameters: ['customer.name'], segments: seg([{ t: '在客户名称输入框输入' }, { p: 'customer.name' }]) },
      { stepId: 3, sourceIndex: 3, sequence: 3, operationMethod: 'aiTap', operationType: 'click', target: '查询按钮', instruction: '点击查询按钮', dynamic: false, informationSource: 'explicit', confidence: 99, status: 'optimized', issues: [], parameters: [], segments: seg([{ t: '点击查询按钮' }]) },
      { stepId: 4, sourceIndex: 4, sequence: 4, operationMethod: 'aiAssert', operationType: 'assert', target: '订单金额', instruction: '断言订单金额为${amount}元', dynamic: false, informationSource: 'inferred', confidence: 80, status: 'needs_confirmation', issues: ['参数 ${amount} 是推测结果，点击可更换'], parameters: ['amount'], segments: seg([{ t: '断言订单金额为' }, { p: 'amount' }, { t: '元' }]) },
    ],
    parameters: ['baseUrl', 'customer.name', 'amount'], appliedParameters: ['baseUrl'], guessedParameters: ['customer.name', 'amount'], suggestions: [], warnings: [],
    summary: '共 4 步；精确匹配参数 1 项；推测参数化 2 项（请确认）',
    candidates: [
      { id: 'customer.name|客户甲', kind: 'semantic', text: '客户甲', variable: 'customer.name', options: [
        { variable: 'customer.name', value: '客户甲', source: 'ai' }, { variable: 'customer.shortName', value: '客户甲', source: 'ai' }, { variable: 'backup.contact', value: '张三', source: 'rule' }] },
      { id: 'amount|3500.00', kind: 'ambiguous', text: '3500.00', variable: 'amount', options: [
        { variable: 'amount', value: '3500.00', source: 'ai' }, { variable: 'order.totalAmount', value: '3500.00', source: 'ai' }] },
    ],
  }
  await page.route('**/api/platform/nlp/optimize', r => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(mock) }))
  await page.reload()
  await page.getByRole('button', { name: '执行', exact: true }).first().waitFor()
  await page.waitForTimeout(800)
  await page.getByRole('button', { name: 'AI 优化' }).first().click()
  const dlg = page.locator('.el-dialog:visible').filter({ hasText: 'AI 优化' })
  await dlg.locator('.step-bubbles .bubble').nth(3).waitFor({ timeout: 10000 })
  await page.waitForTimeout(500)
  const bubbles = (await dlg.locator('.bubble').allInnerTexts()).map(t => t.replace(/\s+/g, ''))
  check('D1 推测参数已直接替换进步骤并标"待确认"', bubbles[1].includes('${customer.name}') && bubbles[1].includes('待确认') && bubbles[3].includes('${amount}元'), bubbles[1] + ' | ' + bubbles[3])
  const marks = dlg.locator('mark.bubble-param')
  check('D1 推测参数带暖色高亮，精确匹配的不带', (await marks.nth(1).getAttribute('class')).includes('is-guessed') && !(await marks.nth(0).getAttribute('class')).includes('is-guessed'))
  check('D1 说明区列出待确认参数', (await dlg.innerText()).includes('待确认参数'))
  await shot(page, 'state-07-optimize-result')

  await marks.nth(1).click()
  const pick = page.locator('.param-pick:visible')
  await pick.waitFor()
  const pickOpts = await pick.locator('.pick-option').allInnerTexts()
  check('D2 点开下拉：按可能性排序（当前 > 模型判断 > 规则推荐）', pickOpts.length === 3 && pickOpts[0].includes('customer.name') && pickOpts[0].includes('当前') && pickOpts[1].includes('customer.shortName') && pickOpts[1].includes('模型判断') && pickOpts[2].includes('backup.contact') && pickOpts[2].includes('规则推荐'), pickOpts.map(t => t.replace(/\s+/g, ' ')).join(' ; '))
  check('D2 下拉最后一栏是自定义输入', await pick.locator('.pick-custom input').count() === 1)
  await shot(page, 'state-08-pick-dropdown')
  await pick.locator('.pick-option').nth(1).click()
  await page.waitForTimeout(500)
  check('D3 选第二个候选 → 步骤换成 ${customer.shortName} 且不再待确认', (await dlg.locator('.bubble').nth(1).innerText()).includes('${customer.shortName}') && !(await dlg.locator('.bubble').nth(1).innerText()).includes('待确认'))
  await dlg.locator('mark.bubble-param').nth(1).click()
  await page.locator('.param-pick:visible input').fill('a b')
  await page.locator('.param-pick:visible').getByRole('button', { name: '确定' }).click()
  check('D4 非法变量名 → 给出原因，不替换', (await page.locator('.param-pick:visible .pick-error').innerText()).includes('变量名只能包含'))
  await page.locator('.param-pick:visible input').fill('my.custom_var[0]')
  await page.locator('.param-pick:visible').getByRole('button', { name: '确定' }).click()
  await page.waitForTimeout(500)
  check('D4 自定义变量 → 替换成功', (await dlg.locator('.bubble').nth(1).innerText()).includes('${my.custom_var[0]}'))
  await shot(page, 'state-09-after-custom')
  await dlg.getByRole('button', { name: '应用到测试描述' }).click()
  await page.waitForTimeout(500)
  const nlpNow = await page.locator('.desc-pane .cm-content').innerText()
  check('D5 应用后写回测试描述', nlpNow.includes('${my.custom_var[0]}') && nlpNow.split('\n').length === 4, JSON.stringify(nlpNow))

  await browser.close()
  fs.writeFileSync(path.join(OUT, 'results.json'), JSON.stringify({ results, case2: CASE2 }, null, 2))
  console.log('SUMMARY ' + results.filter(r => r.ok).length + '/' + results.length)
})().catch(e => { console.error('E2E ERROR', e); process.exit(1) })
