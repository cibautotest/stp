/**
 * 插件端到端：工具栏两行布局、随机数入口移除、Deep Locate 默认开启、
 * 「批量填写数据」弹窗（读取 → 编辑 → JSON 在保存时自动应用）→ 导出。
 *
 * 用 Playwright 自带 Chromium 加载插件（官方 Chrome 137+ 已不支持 --load-extension），
 * 平台接口由本地桩服务代替（不依赖真实后端，也不会触发真实执行）。
 * 运行：node openspec/changes/plugin-toolbar-batch-fill-ui/verification/e2e-plugin.cjs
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
  results.push({ name, ok: !!ok, detail: detail === undefined ? '' : String(detail) })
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
        json(201, { caseId: 'c1', executionId: 'x1', success: true, pageDataConflicts: [] })
      })
      return
    }
    json(404, { error: 'not found: ' + req.url })
  })
  return new Promise(resolve => server.listen(0, '127.0.0.1', () => resolve({ server, port: server.address().port, calls })))
}

const box = (ext, selector) => ext.$eval(selector, el => {
  const r = el.getBoundingClientRect()
  return { top: r.top, bottom: r.bottom, left: r.left, right: r.right, width: r.width, height: r.height }
})
const sameRow = (a, b) => Math.abs((a.top + a.bottom) / 2 - (b.top + b.bottom) / 2) <= 2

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
      viewport: { width: 1080, height: 720 },
      args: [`--disable-extensions-except=${EXT}`, `--load-extension=${EXT}`],
    })
    let worker = ctx.serviceWorkers()[0]
    if (!worker) worker = await ctx.waitForEvent('serviceworker', { timeout: 15000 })
    const extId = new URL(worker.url()).host

    const form = await ctx.newPage()
    await form.goto(`${base}/form.html`)
    await form.bringToFront()

    const ext = await ctx.newPage()
    await ext.goto(`chrome-extension://${extId}/index.html`)
    await ext.evaluate((b) => {
      localStorage.setItem('midscene_auth_token', 'stub-token')
      localStorage.setItem('midscene_auth_username', 'tester')
      localStorage.setItem('midscene_platform_url', b)
      localStorage.setItem('midscene_project_id', 'p1')
      localStorage.setItem('midscene_project_name', '测试项目')
      // 模拟从未手动设置过 Deep Locate
      localStorage.removeItem('midscene-deep-locate')
    }, base)
    await ext.reload()
    await ext.waitForFunction(() => {
      const b = document.getElementById('midscene-page-data-btn')
      return b && !b.disabled
    }, null, { timeout: 15000 })
    check('0 插件加载后进入就绪状态，「批量填写数据」按钮可用', true)

    // 1. 工具栏
    const toolbar = await ext.evaluate(() => {
      const rows = Array.from(document.querySelectorAll('#midscene-toolbar .toolbar-row'))
      return {
        rowCount: rows.length,
        rows: rows.map(r => Array.from(r.children).map(c => c.id || c.className)),
        row1: {
          title: document.querySelector('#midscene-toolbar .toolbar-title')?.textContent,
          user: document.getElementById('midscene-user-display')?.textContent,
          userVisible: getComputedStyle(document.getElementById('midscene-user-display')).display !== 'none',
          logoutVisible: getComputedStyle(document.getElementById('midscene-logout-btn')).display !== 'none',
        },
        row2Texts: rows[1] ? Array.from(rows[1].querySelectorAll('button')).map(b => b.textContent.trim()) : [],
        randomBtn: !!document.getElementById('midscene-random-btn'),
        randomOverlay: !!document.getElementById('midscene-random-overlay'),
      }
    })
    check('1.1 工具栏分为两行', toolbar.rowCount === 2, JSON.stringify(toolbar))
    check('1.2 第一行：插件标题、用户、登出', toolbar.row1.title === '测试用例可视化插件v1.92' && toolbar.row1.userVisible && toolbar.row1.logoutVisible
      && toolbar.rows[0].includes('midscene-user-display') && toolbar.rows[0].includes('midscene-logout-btn'), JSON.stringify(toolbar.row1))
    check('1.3 第二行：批量填写数据、清空、导出步骤', JSON.stringify(toolbar.row2Texts) === JSON.stringify(['批量填写数据', '清空', '导出步骤']), JSON.stringify(toolbar.row2Texts))
    check('1.4 随机数按钮与弹窗已移除', !toolbar.randomBtn && !toolbar.randomOverlay)
    const logoutBox = await box(ext, '#midscene-logout-btn')
    const row2Box = await box(ext, '#midscene-toolbar .toolbar-row:nth-child(2) > button:first-child')
    check('1.5 第一行内容在第二行按钮上方（不重叠）', logoutBox.bottom <= row2Box.top, JSON.stringify({ logoutBox, row2Box }))
    await ext.screenshot({ path: path.join(SHOTS, '01-toolbar.png') })

    // 2. 批量填写数据：读取当前标签页的表单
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
    check('2.1 读取当前页面表单：分组名取网址路径', (await ext.inputValue('#midscene-pd-namespace')) === 'form_html', await ext.inputValue('#midscene-pd-namespace'))
    check('2.2 识别出已填写的 6 个字段（空输入框、搜索框、隐藏域不读取）', rows.length === 6 && !rows.some(r => ['空输入框', '搜索', 'x'].includes(r.name)), JSON.stringify(byName))
    const callout = await ext.textContent('.pd-callout')
    check('2.3 重要说明醒目展示在弹窗顶部', /已填写的.*输入框、下拉框、勾选项.*不需要的字段可删除.*取值可修改/.test(callout.replace(/\s+/g, '')), callout)
    const helps = await ext.$$eval('.pd-callout ~ * .stp-help, #midscene-page-data-card .stp-dialog-header .stp-help, #midscene-page-data-card .pd-top-row .stp-help, #midscene-page-data-card .pd-table .stp-help', els => els.map(e => e.title))
    check('2.4 标题、数据分组、字段名旁各有一个问号提示', helps.length === 3 && helps.every(Boolean), JSON.stringify(helps))
    check('2.5 字段名表头不再带括号说明', (await ext.textContent('.pd-table th:first-child')).replace(/\s+/g, '') === '字段名?', await ext.textContent('.pd-table th:first-child'))
    const nsBox = await box(ext, '#midscene-pd-namespace')
    const readBox = await box(ext, '#midscene-pd-read')
    const addBox = await box(ext, '#midscene-pd-add')
    check('2.6 数据分组、读取本页表单、添加字段在同一行，数据分组最宽',
      sameRow(nsBox, readBox) && sameRow(nsBox, addBox) && nsBox.width > readBox.width * 2 && nsBox.right <= readBox.left,
      JSON.stringify({ nsBox, readBox, addBox }))
    check('2.7 「应用 JSON」按钮已移除', !(await ext.$('#midscene-pd-apply-json')))
    await ext.screenshot({ path: path.join(SHOTS, '02-batch-fill-dialog.png') })

    // 窄视口（接近侧边栏宽度）：弹窗不横向溢出
    await ext.setViewportSize({ width: 420, height: 800 })
    await ext.waitForTimeout(150)
    const narrow = await ext.evaluate(() => {
      const card = document.getElementById('midscene-page-data-card')
      const body = document.querySelector('#midscene-page-data-card .stp-dialog-body')
      const ns = document.getElementById('midscene-pd-namespace').getBoundingClientRect()
      const read = document.getElementById('midscene-pd-read').getBoundingClientRect()
      return { card: card.getBoundingClientRect().width, vw: window.innerWidth, bodyOverflow: body.scrollWidth > body.clientWidth + 1, sameRow: Math.abs((ns.top + ns.bottom) / 2 - (read.top + read.bottom) / 2) <= 2 }
    })
    check('2.8 窄视口下弹窗不超出窗口、内容不横向溢出', narrow.card <= narrow.vw && !narrow.bodyOverflow, JSON.stringify(narrow))
    const narrowCells = await ext.$$eval('#midscene-pd-rows tr:first-child td', tds => tds.map(td => {
      const r = td.getBoundingClientRect()
      const control = td.querySelector('input,select,button')
      const c = control.getBoundingClientRect()
      return { area: getComputedStyle(td).gridArea, w: r.width, controlOverflow: c.width > r.width + 1 }
    }))
    const [nName, nType, nValue, nVar] = narrowCells.map(c => c.w)
    check('2.9 窄视口下字段表改为两行卡片，各控件不被截断',
      narrowCells.length === 5 && narrowCells.every(c => !c.controlOverflow) && nType >= 110 && nVar >= 110 && nName >= 100 && nValue >= 100
        && Math.abs(nName - nValue) <= 1 && (await ext.$$eval('#midscene-pd-rows tr', trs => trs.every(tr => getComputedStyle(tr).display === 'grid'))),
      JSON.stringify(narrowCells))
    await ext.screenshot({ path: path.join(SHOTS, '03-batch-fill-dialog-narrow.png') })
    await ext.setViewportSize({ width: 1080, height: 720 })
    await ext.waitForTimeout(150)

    // 3. 编辑：删除字段、改取值，然后直接改 JSON 点保存（不再需要先点「应用」）
    await ext.evaluate(() => {
      const trs = document.querySelectorAll('#midscene-pd-rows tr')
      trs[trs.length - 1].querySelector('.pd-del').click()
    })
    await ext.locator('#midscene-pd-rows tr').first().locator('.pd-value').fill('李四')
    const afterEdit = JSON.parse(await ext.inputValue('#midscene-pd-json'))
    check('3.1 删字段、改取值后 JSON 预览同步', afterEdit.form_html && afterEdit.form_html['客户名称'] === '李四' && Object.keys(afterEdit.form_html).length === 5, JSON.stringify(afterEdit))
    await ext.fill('#midscene-pd-json', '{ bad json')
    await ext.evaluate(() => document.getElementById('midscene-pd-save').click())
    const errInvalid = await ext.textContent('#midscene-pd-error')
    check('3.2 JSON 有误时保存被拦截并提示', await ext.$eval('#midscene-page-data-overlay', el => el.classList.contains('active')) && /JSON 格式有误/.test(errInvalid), errInvalid)
    await ext.fill('#midscene-pd-json', JSON.stringify({ customer_page2: { '客户名称': '王五', '客户类型': '企业', '同意协议': '', '性别': '女', '请输入手机号': '13900139000' } }))
    await ext.evaluate(() => document.getElementById('midscene-pd-save').click())
    await ext.waitForFunction(() => !document.getElementById('midscene-page-data-overlay').classList.contains('active'), null, { timeout: 5000 })
      .catch(async (e) => { throw new Error('保存未关闭弹窗，提示：' + (await ext.textContent('#midscene-pd-error')) + ' / ' + e.message) })
    const stored = await ext.evaluate(() => ({ data: JSON.parse(localStorage.getItem('midscene_page_data') || '{}'), log: JSON.parse(localStorage.getItem('midscene_step_log') || '{}') }))
    const entry = (stored.data.p1 || [])[0]
    check('3.3 保存时自动应用 JSON：分组与取值按 JSON 保存', entry && entry.namespace === 'customer_page2' && entry.fields.length === 5 && entry.fields[0].name === '客户名称' && entry.fields[0].varName === '客户名称' && entry.fields[0].value === '王五', JSON.stringify(entry))
    const step = (stored.log.p1 || [])[0]
    const expectedStep = '批量填写：输入[客户名称]=${customer_page2.客户名称}；选择[客户类型]=${customer_page2.客户类型}；勾选[同意协议]；单选[性别]=${customer_page2.性别}；输入[请输入手机号]=${customer_page2.请输入手机号}'
    check('3.4 生成批量填写步骤，取值用 ${分组.变量} 引用', step && step.text === expectedStep && step.pageDataId === entry.id, step && step.text)

    // 4. 导出：Deep Locate 默认勾选，导出请求带 deepLocate
    await ext.evaluate(() => document.getElementById('midscene-export-btn').click())
    await ext.waitForSelector('#midscene-modal-overlay.active')
    await ext.waitForFunction(() => document.querySelectorAll('#midscene-environment-select option').length > 1, null, { timeout: 10000 })
    check('4.1 导出弹窗「Midscene 深度定位」默认勾选', await ext.isChecked('#midscene-deep-locate'))
    await ext.fill('#midscene-test-url', 'http://127.0.0.1/form.html')
    await ext.fill('#midscene-case-name', '客户录入')
    await ext.check('input[name=midscene-login-type][value="none"]')
    await ext.waitForFunction(() => document.querySelector('#midscene-directory-select option[value="d1"]') !== null, null, { timeout: 10000 })
    await ext.selectOption('#midscene-directory-select', 'd1')
    await ext.selectOption('#midscene-environment-select', 'e1')
    await ext.evaluate(() => document.getElementById('midscene-modal-copy-btn').click())
    await ext.waitForFunction(() => /已创建/.test(document.getElementById('midscene-msg-banner').textContent), null, { timeout: 10000 })
      .catch(async (e) => { throw new Error('导出未成功，提示：' + (await ext.textContent('#midscene-msg-banner')) + ' / ' + e.message) })
    const body = stub.calls[0]
    check('4.2 导出请求带 deepLocate=true', body && body.deepLocate === true, JSON.stringify(body && { deepLocate: body.deepLocate, replanningCycleLimit: body.replanningCycleLimit }))
    check('4.3 导出请求带执行环境与 midsceneJson', body && body.environmentId === 'e1' && body.midsceneJson && body.midsceneJson.customer_page2['客户名称'] === '王五', JSON.stringify(body && body.environmentId))

    // 5. playground 菜单里的 Deep Locate：未手动设置过时默认开启；用户显式关闭过则保持关闭
    const readPlaygroundDeepLocate = async () => {
      // 面板左上角「菜单」按钮（class 含 ant-dropdown-trigger）点开后的菜单里有 Deep Locate 开关
      const triggers = await ext.$$eval('#root button.ant-dropdown-trigger', els => els.length)
      let state = null
      for (let i = 0; i < triggers && state === null; i++) {
        await ext.evaluate(n => document.querySelectorAll('#root button.ant-dropdown-trigger')[n].click(), i)
        await ext.waitForFunction(() => Array.from(document.querySelectorAll('label')).some(l => l.textContent.trim() === 'Deep Locate'), null, { timeout: 3000 }).catch(() => {})
        state = await ext.evaluate(() => {
          const label = Array.from(document.querySelectorAll('label')).find(l => l.textContent.trim() === 'Deep Locate')
          const input = label && label.querySelector('input')
          return input ? input.checked : null
        })
        await ext.keyboard.press('Escape')
        await ext.waitForTimeout(200)
      }
      return { triggers, state }
    }
    check('5.1 未手动设置过时，playground 的 Deep Locate 默认开启', (await readPlaygroundDeepLocate()).state === true)
    await ext.evaluate(() => localStorage.setItem('midscene-deep-locate', 'false'))
    await ext.reload()
    await ext.waitForFunction(() => {
      const b = document.getElementById('midscene-page-data-btn')
      return b && !b.disabled
    }, null, { timeout: 15000 })
    await ext.waitForTimeout(800)
    check('5.2 用户手动关闭过时，Deep Locate 保持关闭', (await readPlaygroundDeepLocate()).state === false)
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
