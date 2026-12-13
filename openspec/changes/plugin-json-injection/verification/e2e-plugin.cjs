/**
 * 插件端到端：录制时「填写本页数据」→ 保存为填写步骤 → 导出时带执行环境与 midsceneJson。
 *
 * 用 Playwright 自带 Chromium 加载插件（官方 Chrome 137+ 已不支持 --load-extension），
 * 平台接口由本地桩服务代替（不依赖真实后端，也不会触发真实执行）。
 * 运行：node openspec/changes/plugin-json-injection/verification/e2e-plugin.cjs
 */
const path = require('path')
const fs = require('fs')
const os = require('os')
const http = require('http')
const { chromium } = require(path.resolve(__dirname, '../../../../execute-service/node_modules/playwright'))

const ROOT = path.resolve(__dirname, '../../../..')
const EXT = path.join(ROOT, '测试用例可视化插件-v1.92')
const SHOTS = path.join(__dirname, 'screenshots')
const results = []

const check = (name, ok, detail) => {
  results.push({ name, ok: !!ok, detail })
  console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : '  -> ' + detail))
}

const FORM_HTML = `<!doctype html><html><head><meta charset="utf-8"><title>客户录入</title></head><body>
<form>
  <div class="form-group"><label for="name">客户名称：</label><input id="name" name="custName" value="张三"></div>
  <div class="form-group"><label for="type">客户类型：</label>
    <select id="type"><option value="">请选择</option><option value="p" selected>个人</option><option value="e">企业</option></select></div>
  <div class="form-group"><label for="phone">手机号</label><input id="phone" placeholder="请输入手机号" value="13800138000"></div>
  <div class="form-group"><label><input type="checkbox" name="agree" checked> 同意协议</label></div>
  <div class="form-group"><label><input type="checkbox" name="other"> 其它</label></div>
  <div class="form-group"><span class="label">性别：</span>
    <label><input type="radio" name="gender" value="m" checked> 男</label>
    <label><input type="radio" name="gender" value="f"> 女</label></div>
  <div class="form-group"><label for="memo">备注：</label><textarea id="memo">备注内容</textarea></div>
  <div class="form-group"><input id="empty" placeholder="空输入框"></div>
  <div class="form-group"><input type="search" placeholder="搜索"></div>
  <input type="hidden" name="token" value="x">
</form></body></html>`

function startStub() {
  const calls = []
  const server = http.createServer((req, res) => {
    const url = req.url.split('?')[0]
    const query = Object.fromEntries(new URL(req.url, 'http://x').searchParams)
    const json = (status, body) => { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(body)) }
    if (req.url.startsWith('/form.html')) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }); res.end(FORM_HTML); return
    }
    if (url.endsWith('/auth/me')) return json(200, { id: 1, username: 'tester' })
    if (url.endsWith('/projects')) return json(200, [{ id: 'p1', name: '测试项目' }])
    if (url.endsWith('/case-directories')) return json(200, [{ id: 'd1', name: '根目录', projectId: query.projectId }])
    if (url.endsWith('/login-methods')) return json(200, [])
    if (url.endsWith('/environments')) return json(200, [{ id: 'e1', name: 'SIT', baseUrl: 'http://sit.example.com', projectId: query.projectId }])
    if (url.endsWith('/create-and-execute')) {
      let body = ''
      req.on('data', c => { body += c })
      req.on('end', () => {
        calls.push(JSON.parse(body))
        json(201, { caseId: 'c1', executionId: 'x1', success: true, pageDataConflicts: ['customer_page2.客户名称'] })
      })
      return
    }
    json(404, { error: 'not found: ' + req.url })
  })
  return new Promise(resolve => server.listen(0, '127.0.0.1', () => resolve({ server, port: server.address().port, calls })))
}

;(async () => {
  fs.mkdirSync(SHOTS, { recursive: true })
  const stub = await startStub()
  const base = `http://127.0.0.1:${stub.port}`
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-ext-'))
  let ctx
  try {
    ctx = await chromium.launchPersistentContext(profile, {
      // 本机没有 execute-service 这版 Playwright 对应的 Chromium，改用已安装的另一版（协议兼容）
      executablePath: process.env.STP_CHROMIUM || undefined,
      channel: process.env.STP_CHROMIUM ? undefined : 'chromium',
      headless: true,
      args: [`--disable-extensions-except=${EXT}`, `--load-extension=${EXT}`],
    })
    let worker = ctx.serviceWorkers()[0]
    if (!worker) worker = await ctx.waitForEvent('serviceworker', { timeout: 15000 })
    const extId = new URL(worker.url()).host

    // 被测页面：表单已填好数据
    const form = await ctx.newPage()
    await form.goto(`${base}/form.html`)
    await form.bringToFront()

    // 插件页面（侧边栏页面直接作为标签页打开）
    const ext = await ctx.newPage()
    await ext.goto(`chrome-extension://${extId}/index.html`)
    await ext.evaluate((b) => {
      localStorage.setItem('midscene_auth_token', 'stub-token')
      localStorage.setItem('midscene_auth_username', 'tester')
      localStorage.setItem('midscene_platform_url', b)
      localStorage.setItem('midscene_project_id', 'p1')
      localStorage.setItem('midscene_project_name', '测试项目')
    }, base)
    await ext.reload()
    await ext.waitForFunction(() => {
      const b = document.getElementById('midscene-page-data-btn')
      return b && !b.disabled
    }, null, { timeout: 15000 })
    check('0 插件加载后进入就绪状态，「填写本页数据」按钮可用', true)

    // 1. 填写本页数据：读取当前标签页的表单
    await form.bringToFront()
    await ext.evaluate(() => document.getElementById('midscene-page-data-btn').click())
    await ext.waitForSelector('#midscene-page-data-overlay.active')
    await ext.waitForFunction(() => document.querySelectorAll('#midscene-pd-rows tr').length > 0, null, { timeout: 10000 })
    const rows = await ext.$$eval('#midscene-pd-rows tr', trs => trs.map(tr => ({
      name: tr.querySelector('.pd-name').value,
      type: tr.querySelector('.pd-type').value,
      value: tr.querySelector('.pd-value').value,
      var: tr.querySelector('.pd-var').value,
    })))
    const byName = Object.fromEntries(rows.map(r => [r.name, r]))
    check('1.1 读取当前页面表单：分组名取网址路径', (await ext.inputValue('#midscene-pd-namespace')) === 'form_html', await ext.inputValue('#midscene-pd-namespace'))
    check('1.2 输入框：按标签识别并带出取值', byName['客户名称'] && byName['客户名称'].type === 'input' && byName['客户名称'].value === '张三', JSON.stringify(byName['客户名称']))
    check('1.3 按 placeholder 识别输入框', byName['请输入手机号'] && byName['请输入手机号'].value === '13800138000', JSON.stringify(byName['请输入手机号']))
    check('1.4 原生下拉框：取已选项文字', byName['客户类型'] && byName['客户类型'].type === 'select' && byName['客户类型'].value === '个人', JSON.stringify(byName['客户类型']))
    check('1.5 复选框：只带出已勾选的', byName['同意协议'] && byName['同意协议'].type === 'check' && !byName['其它'], JSON.stringify([byName['同意协议'], byName['其它']]))
    check('1.6 单选：按表单项标签分组、取已选项', byName['性别'] && byName['性别'].type === 'radio' && byName['性别'].value === '男', JSON.stringify(byName['性别']))
    check('1.7 多行文本带出取值', byName['备注'] && byName['备注'].value === '备注内容', JSON.stringify(byName['备注']))
    check('1.8 空输入框、搜索框、隐藏域不读取', !rows.some(r => ['空输入框', '搜索', 'x'].includes(r.name)) && rows.length === 6, 'rows=' + rows.length)
    const jsonPreview = JSON.parse(await ext.inputValue('#midscene-pd-json'))
    check('1.9 JSON 预览按分组组织', jsonPreview.form_html && Object.keys(jsonPreview.form_html).length === 6, await ext.inputValue('#midscene-pd-json'))
    await ext.screenshot({ path: path.join(SHOTS, '01-page-data-dialog.png') })

    // 2. 编辑：删除字段、修改分组、修改 JSON 后应用
    await ext.evaluate(() => {
      const trs = document.querySelectorAll('#midscene-pd-rows tr')
      trs[trs.length - 1].querySelector('.pd-del').click()
    })
    await ext.fill('#midscene-pd-namespace', 'customer_page')
    // 第一行是「客户名称」
    await ext.locator('#midscene-pd-rows tr').first().locator('.pd-value').fill('李四')
    const afterEdit = JSON.parse(await ext.inputValue('#midscene-pd-json'))
    check('2.1 改分组、改取值、删字段后 JSON 预览同步', afterEdit.customer_page && afterEdit.customer_page['客户名称'] === '李四' && Object.keys(afterEdit.customer_page).length === 5, JSON.stringify(afterEdit))
    await ext.evaluate(() => {
      const el = document.getElementById('midscene-pd-json')
      el.value = JSON.stringify({ customer_page2: { '客户名称': '王五', '客户类型': '企业', '同意协议': '', '性别': '女', '请输入手机号': '13900139000' } })
      document.getElementById('midscene-pd-apply-json').click()
    })
    const applied = await ext.$$eval('#midscene-pd-rows tr', trs => trs.map(tr => [tr.querySelector('.pd-var').value, tr.querySelector('.pd-type').value, tr.querySelector('.pd-value').value]))
    check('2.2 修改 JSON 后应用：分组、取值按 JSON 更新，控件类型保留',
      (await ext.inputValue('#midscene-pd-namespace')) === 'customer_page2'
      && JSON.stringify(applied) === JSON.stringify([['客户名称', 'input', '王五'], ['客户类型', 'select', '企业'], ['同意协议', 'check', ''], ['性别', 'radio', '女'], ['请输入手机号', 'input', '13900139000']]),
      JSON.stringify(applied))

    // 3. 保存为填写步骤
    await ext.evaluate(() => document.getElementById('midscene-pd-save').click())
    await ext.waitForFunction(() => !document.getElementById('midscene-page-data-overlay').classList.contains('active'), null, { timeout: 5000 })
      .catch(async (e) => { throw new Error('保存未关闭弹窗，提示：' + (await ext.textContent('#midscene-pd-error')) + ' / ' + e.message) })
    const stored = await ext.evaluate(() => ({ data: JSON.parse(localStorage.getItem('midscene_page_data') || '{}'), log: JSON.parse(localStorage.getItem('midscene_step_log') || '{}') }))
    const entry = (stored.data.p1 || [])[0]
    check('3.1 页面数据按项目保存', entry && entry.namespace === 'customer_page2' && entry.fields.length === 5, JSON.stringify(entry))
    const step = (stored.log.p1 || [])[0]
    const expectedStep = '批量填写：输入[客户名称]=${customer_page2.客户名称}；选择[客户类型]=${customer_page2.客户类型}；勾选[同意协议]；单选[性别]=${customer_page2.性别}；输入[请输入手机号]=${customer_page2.请输入手机号}'
    check('3.2 步骤日志生成批量填写步骤，取值用 ${分组.变量} 引用而不是写死', step && step.text === expectedStep && step.pageDataId === entry.id, step && step.text)

    // 4. 导出：选择执行环境，带上 midsceneJson
    await ext.evaluate(() => document.getElementById('midscene-export-btn').click())
    await ext.waitForSelector('#midscene-modal-overlay.active')
    await ext.waitForFunction(() => document.querySelectorAll('#midscene-environment-select option').length > 1, null, { timeout: 10000 })
    check('4.1 导出弹窗有执行环境下拉（来自平台）', (await ext.$$eval('#midscene-environment-select option', o => o.map(x => x.textContent))).some(t => t.includes('SIT')))
    check('4.2 页面数据清单显示已保存的数据', (await ext.textContent('#midscene-page-data-list')).includes('customer_page2'), await ext.textContent('#midscene-page-data-list'))
    await ext.fill('#midscene-test-url', 'http://127.0.0.1/form.html')
    await ext.fill('#midscene-case-name', '客户录入')
    await ext.check('input[name=midscene-login-type][value="none"]')
    await ext.waitForFunction(() => document.querySelector('#midscene-directory-select option[value="d1"]') !== null, null, { timeout: 10000 })
    await ext.selectOption('#midscene-directory-select', 'd1')
    await ext.screenshot({ path: path.join(SHOTS, '02-export-dialog.png') })

    // 4.3 未选执行环境时拦截
    await ext.evaluate(() => document.getElementById('midscene-modal-copy-btn').click())
    await ext.waitForFunction(() => /执行环境/.test(document.getElementById('midscene-msg-banner').textContent), null, { timeout: 5000 })
    check('4.3 带页面数据但未选执行环境：拦截并提示', true)

    await ext.selectOption('#midscene-environment-select', 'e1')
    await ext.evaluate(() => document.getElementById('midscene-modal-copy-btn').click())
    await ext.waitForFunction(() => /已创建/.test(document.getElementById('midscene-msg-banner').textContent), null, { timeout: 10000 })
      .catch(async (e) => { throw new Error('导出未成功，提示：' + (await ext.textContent('#midscene-msg-banner')) + ' / ' + e.message) })
    const body = stub.calls[0]
    check('4.4 导出请求带执行环境', body && body.environmentId === 'e1', JSON.stringify(body))
    check('4.5 midsceneJson 是真正的 JSON 对象（分组 → 字段 → 取值）', body && body.midsceneJson && body.midsceneJson.customer_page2 && body.midsceneJson.customer_page2['客户名称'] === '王五', JSON.stringify(body && body.midsceneJson))
    check('4.6 步骤里的取值是占位符', body && body.nlp.includes('${customer_page2.客户名称}') && !body.nlp.includes('王五'), JSON.stringify(body && body.nlp))
    check('4.7 冲突字段在提示里说明', (await ext.textContent('#midscene-msg-banner')).includes('customer_page2.客户名称'), await ext.textContent('#midscene-msg-banner'))
    await ext.screenshot({ path: path.join(SHOTS, '03-export-done.png') })

    // 5. 重新编辑与删除
    await ext.evaluate(() => document.querySelector('#midscene-page-data-list button:not(.pd-del)').click())
    await ext.waitForSelector('#midscene-page-data-overlay.active')
    check('5.1 可重新编辑已保存的页面数据', (await ext.inputValue('#midscene-pd-namespace')) === 'customer_page2' && (await ext.$$('#midscene-pd-rows tr')).length === 5)
    await ext.evaluate(() => document.getElementById('midscene-pd-cancel').click())
    await ext.evaluate(() => document.querySelector('#midscene-page-data-list .pd-del').click())
    const afterDelete = await ext.evaluate(() => ({ data: JSON.parse(localStorage.getItem('midscene_page_data') || '{}'), log: JSON.parse(localStorage.getItem('midscene_step_log') || '{}') }))
    check('5.2 删除页面数据后，对应的填写步骤一并移除', !(afterDelete.data.p1 || []).length && !(afterDelete.log.p1 || []).length, JSON.stringify(afterDelete))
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
