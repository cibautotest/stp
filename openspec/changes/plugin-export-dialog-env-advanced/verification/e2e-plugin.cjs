/**
 * 插件端到端：导出弹窗（字段顺序、高级折叠、问号提示）、步骤勾选规则、
 * 执行环境（隐藏测试网址与登录方式、新建环境并同步平台）。
 *
 * 用 Playwright 自带 Chromium 加载插件（官方 Chrome 137+ 已不支持 --load-extension），
 * 平台接口由本地桩服务代替（不依赖真实后端，也不会触发真实执行）。
 * 运行：node openspec/changes/plugin-export-dialog-env-advanced/verification/e2e-plugin.cjs
 */
const path = require('path')
const fs = require('fs')
const os = require('os')
const http = require('http')
const { chromium } = require(path.resolve(__dirname, '../../../../execute-service/node_modules/playwright'))

const ROOT = path.resolve(__dirname, '../../../..')
// STP_EXT_DIR：指定要验证的插件目录（例如把 midscene-extension.zip 解压后的目录），默认验证源码目录
const EXT = process.env.STP_EXT_DIR || path.join(ROOT, '测试用例可视化插件-v1.92')
const SHOTS = path.join(__dirname, 'screenshots')
const results = []

const check = (name, ok, detail) => {
  results.push({ name, ok: !!ok, detail: detail === undefined ? '' : String(detail) })
  console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : '  -> ' + detail))
}

function startStub() {
  const calls = { createAndExecute: [], environments: [] }
  const envs = [{ id: 'e1', name: 'SIT', baseUrl: 'http://sit.example.com', projectId: 'p1', defaultLoginMethodId: null }]
  const server = http.createServer((req, res) => {
    const url = req.url.split('?')[0]
    const query = Object.fromEntries(new URL(req.url, 'http://x').searchParams)
    const json = (status, body) => { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(body)) }
    const readBody = done => {
      let body = ''
      req.on('data', c => { body += c })
      req.on('end', () => done(body ? JSON.parse(body) : {}))
    }
    if (url.endsWith('/auth/me')) return json(200, { id: 1, username: 'tester' })
    if (url === '/form.html') {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }); res.end('<!doctype html><title>表单页</title><body>表单页</body>'); return
    }
    if (url.endsWith('/projects')) return json(200, [{ id: 'p1', name: '测试项目' }])
    if (url.endsWith('/case-directories')) return json(200, [{ id: 'd1', name: '根目录', projectId: query.projectId }])
    if (url.endsWith('/login-methods')) return json(200, [{ id: 'lm1', projectId: 'p1', type: 'local', username: 'admin', name: 'admin', cacheStatus: 'uncached' }])
    if (url.endsWith('/environments') && req.method === 'POST') {
      return readBody(body => {
        calls.environments.push(body)
        const env = { id: 'e2', projectId: body.projectId, name: body.name, baseUrl: body.baseUrl, defaultLoginMethodId: body.defaultLoginMethodId || null }
        envs.push(env)
        json(201, env)
      })
    }
    if (url.endsWith('/environments')) return json(200, envs.filter(e => e.projectId === query.projectId))
    if (url.endsWith('/create-and-execute')) {
      return readBody(body => {
        calls.createAndExecute.push(body)
        json(201, { caseId: 'c1', executionId: 'x1', success: true, pageDataConflicts: [] })
      })
    }
    json(404, { error: 'not found: ' + req.url })
  })
  return new Promise(resolve => server.listen(0, '127.0.0.1', () => resolve({ server, port: server.address().port, calls })))
}

const modalOrder = ext => ext.evaluate(() => {
  const all = Array.from(document.querySelectorAll('#midscene-modal *'))
  const pos = sel => { const el = document.querySelector(sel); return el ? all.indexOf(el) : -1 }
  return {
    project: pos('#midscene-project-select'),
    directory: pos('#midscene-directory-select'),
    environment: pos('#midscene-environment-select'),
    testUrl: pos('#midscene-test-url'),
    login: pos('input[name=midscene-login-type]'),
    caseName: pos('#midscene-case-name'),
    steps: pos('#midscene-steps-container'),
    advanced: pos('#midscene-advanced-body'),
  }
})
const isVisible = (ext, sel) => ext.$eval(sel, el => {
  const r = el.getBoundingClientRect()
  return getComputedStyle(el).display !== 'none' && getComputedStyle(el).visibility !== 'hidden' && r.width > 0 && r.height > 0
}).catch(() => false)
const settle = ext => ext.waitForTimeout(400)
const clickGenerate = ext => ext.evaluate(() => document.getElementById('midscene-modal-copy-btn').click())
const waitCreated = ext => ext.waitForFunction(() => /已创建/.test(document.getElementById('midscene-msg-banner').textContent), null, { timeout: 8000 })
  .catch(async e => { throw new Error('生成未成功，提示：' + (await ext.textContent('#midscene-msg-banner')) + ' / ' + e.message) })

;(async () => {
  fs.mkdirSync(SHOTS, { recursive: true })
  const stub = await startStub()
  const base = `http://127.0.0.1:${stub.port}`
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-ext-'))
  let ctx
  try {
    ctx = await chromium.launchPersistentContext(profile, {
      executablePath: process.env.STP_CHROMIUM || undefined,
      channel: process.env.STP_CHROMIUM ? undefined : 'chromium',
      headless: true,
      viewport: { width: 1080, height: 900 },
      args: [`--disable-extensions-except=${EXT}`, `--load-extension=${EXT}`],
    })
    let worker = ctx.serviceWorkers()[0]
    if (!worker) worker = await ctx.waitForEvent('serviceworker', { timeout: 15000 })
    const extId = new URL(worker.url()).host
    const form = await ctx.newPage()
    await form.goto(`${base}/form.html`)
    const ext = await ctx.newPage()
    await ext.goto(`chrome-extension://${extId}/index.html`)
    await ext.evaluate((b) => {
      localStorage.setItem('midscene_auth_token', 'stub-token')
      localStorage.setItem('midscene_auth_username', 'tester')
      localStorage.setItem('midscene_platform_url', b)
      localStorage.setItem('midscene_project_id', 'p1')
      localStorage.setItem('midscene_project_name', '测试项目')
      localStorage.setItem('midscene_export_form', JSON.stringify({ projectId: 'p1', testUrl: 'http://127.0.0.1/form.html' }))
      // 复现问题：一条实际失败的指令被判成了 success
      localStorage.setItem('midscene_step_log', JSON.stringify({ p1: [
        { text: 'aiAct: 断言页面里有救金', status: 'success', ts: 1 },
        { text: 'aiAct: 点击确定', status: 'success', ts: 2 },
      ] }))
    }, base)
    await ext.reload()
    await ext.waitForFunction(() => {
      const b = document.getElementById('midscene-page-data-btn')
      return b && !b.disabled
    }, null, { timeout: 15000 })
    // 页面就绪后模拟对话区：一条响应里有 Task failed 的指令 + 一条正常指令
    await ext.evaluate(() => {
      document.getElementById('root').insertAdjacentHTML('beforeend',
        '<div id="e2e-conv">' +
        '<div class="user-message-bubble">aiAct: 断言页面里有救金</div>' +
        '<div>Plan - 断言页面里有救金<br>Task failed: 页面中没有找到"救金"。</div>' +
        '<div class="user-message-bubble">aiAct: 点击确定</div>' +
        '<div>Tap - 点击确定</div>' +
        '</div>')
    })
    check('0 插件加载后进入就绪状态', true)

    // ── A. 导出弹窗结构与默认状态 ─────────────────────────────
    await ext.evaluate(() => document.getElementById('midscene-export-btn').click())
    await ext.waitForSelector('#midscene-modal-overlay.active')
    await ext.waitForFunction(() => document.querySelector('#midscene-environment-select option[value="e1"]') !== null, null, { timeout: 10000 })
    const order = await modalOrder(ext)
    const ordered = order.project < order.directory && order.directory < order.environment && order.environment < order.testUrl
      && order.testUrl < order.login && order.login < order.caseName && order.caseName < order.steps && order.steps < order.advanced
    check('A1 字段顺序：项目名称、项目目录、执行环境、测试网址、登录方式、用例名称、测试步骤、高级', ordered, JSON.stringify(order))
    check('A2 「高级」默认收起', !(await isVisible(ext, '#midscene-advanced-body')))
    const inAdvanced = await ext.$eval('#midscene-advanced-body', el => !!el.querySelector('#midscene-deep-locate') && !!el.querySelector('#midscene-replan-limit')).catch(() => false)
    check('A3 深度定位与重规划次数放在「高级」里，深度定位默认勾选', inAdvanced && await ext.isChecked('#midscene-deep-locate'))
    check('A4 定位精度不在弹窗主体里单独占一行', !(await ext.$('#midscene-modal-body > .midscene-form-group #midscene-deep-locate')))
    const hints = await ext.$$eval('#midscene-modal-body .midscene-test-url-hint', els => els.map(e => e.textContent.trim()).filter(Boolean))
    check('A5 弹窗里不再有灰色说明文字', hints.length === 0, JSON.stringify(hints))
    const helps = await ext.$$eval('#midscene-modal-body .stp-help', els => els.map(e => e.title))
    check('A6 测试网址、执行环境、高级的说明在标题旁的问号里', helps.length >= 3 && helps.some(t => /自动填写当前页面网址/.test(t)) && helps.some(t => /执行环境决定|环境地址/.test(t)) && helps.some(t => /深度定位/.test(t)), JSON.stringify(helps))
    await settle(ext)
    await ext.screenshot({ path: path.join(SHOTS, '01-export-dialog.png') })
    await ext.evaluate(() => { const t = document.getElementById('midscene-advanced-toggle'); if (t) t.click() })
    check('A7 点击「高级」后展开', await isVisible(ext, '#midscene-advanced-body'))
    await ext.evaluate(() => { const t = document.getElementById('midscene-advanced-toggle'); if (t) t.click() })
    check('A8 再次点击「高级」后收起', !(await isVisible(ext, '#midscene-advanced-body')))

    // ── B. 步骤勾选：Task failed 一定失败 ───────────────────────
    await ext.waitForFunction(() => document.querySelectorAll('#midscene-steps-container .midscene-step-item').length >= 3, null, { timeout: 5000 }).catch(() => {})
    const steps = await ext.$$eval('#midscene-steps-container .midscene-step-item', items => items.map(item => ({
      text: item.querySelector('.midscene-step-text').textContent.trim(),
      checked: item.querySelector('.midscene-step-checkbox').checked,
      failure: /failure/.test(item.querySelector('.midscene-step-status').className),
    })))
    const failedStep = steps.find(s => s.text === 'aiAct: 断言页面里有救金')
    const okStep = steps.find(s => s.text === 'aiAct: 点击确定')
    check('B1 响应里有 Task failed 的步骤默认不勾选并标为失败', !!failedStep && failedStep.checked === false && failedStep.failure === true, JSON.stringify(steps))
    check('B2 正常步骤保持勾选', !!okStep && okStep.checked === true && okStep.failure === false, JSON.stringify(okStep))
    const storedLog = await ext.evaluate(() => JSON.parse(localStorage.getItem('midscene_step_log') || '{}').p1 || [])
    const storedFailed = storedLog.find(s => s.text === 'aiAct: 断言页面里有救金')
    check('B3 失败状态同步写回步骤日志', !!storedFailed && storedFailed.status === 'failure', JSON.stringify(storedLog.map(s => s.status)))
    await settle(ext)
    await ext.screenshot({ path: path.join(SHOTS, '02-export-dialog-steps.png') })

    // ── C. 选了执行环境：隐藏测试网址与登录方式 ────────────────
    await ext.evaluate(() => document.getElementById('midscene-modal-close').click())
    await ext.evaluate(() => document.getElementById('midscene-export-btn').click())
    check('C1 未选执行环境时，测试网址与登录方式显示', (await isVisible(ext, '#midscene-test-url-group')) && (await isVisible(ext, '#midscene-login-section')))
    await ext.selectOption('#midscene-environment-select', 'e1')
    check('C2 选择执行环境后，测试网址与登录方式隐藏', !(await isVisible(ext, '#midscene-test-url-group')) && !(await isVisible(ext, '#midscene-login-section')))
    await settle(ext)
    await ext.screenshot({ path: path.join(SHOTS, '03-export-dialog-with-env.png') })
    await ext.evaluate(() => document.getElementById('midscene-environment-select').value = '')
    await ext.evaluate(() => document.getElementById('midscene-environment-select').dispatchEvent(new Event('change', { bubbles: true })))
    check('C3 取消执行环境后，测试网址与登录方式重新显示', (await isVisible(ext, '#midscene-test-url-group')) && (await isVisible(ext, '#midscene-login-section')))
    await ext.selectOption('#midscene-environment-select', 'e1')
    await ext.waitForFunction(() => document.querySelector('#midscene-directory-select option[value="d1"]') !== null, null, { timeout: 10000 })
    await ext.selectOption('#midscene-directory-select', 'd1')
    await ext.fill('#midscene-case-name', '选择已有环境')
    await clickGenerate(ext)
    await waitCreated(ext)
    const req1 = stub.calls.createAndExecute[0]
    check('C4 选环境生成：请求带 environmentId，不带测试网址与登录方式', req1 && req1.environmentId === 'e1' && req1.targetUrl === undefined && req1.loginMethodId === undefined, JSON.stringify(req1))
    check('C5 选环境生成：请求带 deepLocate=true', req1 && req1.deepLocate === true, JSON.stringify(req1 && req1.deepLocate))

    // ── D. 新建执行环境：点「生成用例」时同步到平台 ──────────────
    // 上一步生成后已有步骤都被标记为已生成，这里补一条新步骤；并把表单页切到前台，让「当前页面网址」是表单页
    await ext.evaluate(() => {
      const all = JSON.parse(localStorage.getItem('midscene_step_log') || '{}')
      all.p1.push({ text: 'aiAct: 输入客户名称', status: 'success', ts: 3 })
      localStorage.setItem('midscene_step_log', JSON.stringify(all))
    })
    await form.bringToFront()
    await ext.evaluate(() => document.getElementById('midscene-modal-close').click())
    await ext.evaluate(() => document.getElementById('midscene-export-btn').click())
    await ext.waitForFunction(() => document.querySelector('#midscene-environment-select option[value="__CREATE_NEW_ENV__"]') !== null, null, { timeout: 10000 })
    await ext.bringToFront()
    await ext.selectOption('#midscene-environment-select', '__CREATE_NEW_ENV__')
    check('D1 选择「新建执行环境…」后出现名称、地址、默认登录账户', (await isVisible(ext, '#midscene-new-environment-group')) && (await isVisible(ext, '#midscene-new-environment-name')) && (await isVisible(ext, '#midscene-new-environment-url')) && (await isVisible(ext, '#midscene-new-environment-login')))
    const prefilled = await ext.inputValue('#midscene-new-environment-url')
    const currentTestUrl = await ext.inputValue('#midscene-test-url')
    check('D2 环境地址预填为测试网址的站点地址（协议 + 主机 + 端口）', currentTestUrl === `${base}/form.html` && prefilled === base, JSON.stringify({ currentTestUrl, prefilled }))
    await settle(ext)
    await ext.screenshot({ path: path.join(SHOTS, '04-export-dialog-new-env.png') })
    await ext.waitForFunction(() => document.querySelector('#midscene-directory-select option[value="d1"]') !== null, null, { timeout: 10000 })
    await ext.selectOption('#midscene-directory-select', 'd1')
    await ext.fill('#midscene-case-name', '新建环境')
    await clickGenerate(ext)
    const missing = await ext.textContent('#midscene-msg-banner')
    check('D3 未填环境名称时提示并不同步', /请输入.*环境名称/.test(missing) && stub.calls.environments.length === 0, missing)
    await ext.fill('#midscene-new-environment-name', 'UAT')
    await ext.selectOption('#midscene-new-environment-login', 'lm1')
    await clickGenerate(ext)
    await waitCreated(ext)
    const created = stub.calls.environments[0]
    check('D4 生成用例时先把新环境同步到平台', created && created.projectId === 'p1' && created.name === 'UAT' && created.baseUrl === base && created.defaultLoginMethodId === 'lm1', JSON.stringify(created))
    const req2 = stub.calls.createAndExecute[1]
    check('D5 生成请求使用新建的环境', req2 && req2.environmentId === 'e2' && req2.loginMethodId === undefined && req2.targetUrl === undefined, JSON.stringify(req2))
    check('D6 生成后下拉框选中新建的环境', (await ext.inputValue('#midscene-environment-select')) === 'e2', await ext.inputValue('#midscene-environment-select'))
    check('D7 失败步骤不在生成的用例里，新生成的用例只含勾选的步骤', req2 && !/断言页面里有救金/.test(req2.nlp) && /输入客户名称/.test(req2.nlp), JSON.stringify(req2 && req2.nlp))

    // ── E. 不选执行环境：测试网址与登录方式必填 ──────────────────
    await ext.evaluate(() => document.getElementById('midscene-modal-close').click())
    await ext.evaluate(() => document.getElementById('midscene-export-btn').click())
    await ext.waitForFunction(() => document.querySelector('#midscene-environment-select option[value="e1"]') !== null, null, { timeout: 10000 })
    await ext.evaluate(() => document.getElementById('midscene-environment-select').value = '')
    await ext.evaluate(() => document.getElementById('midscene-environment-select').dispatchEvent(new Event('change', { bubbles: true })))
    check('E1 不选环境时显示登录方式供选择', await isVisible(ext, '#midscene-login-section input[name=midscene-login-type][value="local"]'))
    await ext.fill('#midscene-test-url', '')
    await ext.fill('#midscene-case-name', '不选环境')
    await clickGenerate(ext)
    const noUrl = await ext.textContent('#midscene-msg-banner')
    check('E2 不选环境时测试网址必填', /请输入测试网址/.test(noUrl), noUrl)
  } catch (e) {
    check('脚本执行出错', false, e && e.stack || String(e))
  } finally {
    if (ctx) await ctx.close().catch(() => {})
    stub.server.close()
    try { fs.rmSync(profile, { recursive: true, force: true }) } catch (e) {}
  }
  const failed = results.filter(r => !r.ok)
  fs.writeFileSync(path.join(SHOTS, 'results.json'), JSON.stringify(results, null, 2))
  console.log(`\n${results.length - failed.length}/${results.length} passed`)
  process.exit(failed.length ? 1 : 0)
})()
