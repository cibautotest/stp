// 插件真实扩展环境验收：用完整版 Chromium 加载未打包插件目录（MV3 service worker 正常启动），
// 走一遍 登录 → 选项目 → 导出弹窗（真实接口数据）→ 随机数 → 清空确认 → 登出确认 → 创建项目失败就地报错，
// 浅色 / 深色各截图。全程只读，不创建用例、不新建项目（创建项目请求被拦截为失败）。
// 用法（仓库根目录）：node openspec/changes/ui-motion-design-unify/verification/plugin-live.cjs
// 前置：本地 platform 已启动（默认 http://localhost:8081，可用 STP_PLATFORM_URL 覆盖）；
//       账号为本地开发默认的 sysadmin（可用 STP_USER / STP_PASS 覆盖）；
//       本机 ms-playwright 下有完整版 chromium（官方 Chrome 137+ 已不支持 --load-extension，无头 shell 不支持扩展）。
const fs = require('fs')
const os = require('os')
const path = require('path')
const { chromium } = require('../../../../execute-service/node_modules/playwright')

const EXT = path.resolve(__dirname, '../../../../测试用例可视化插件-v1.92')
const OUT = path.join(__dirname, 'screenshots')
const PLATFORM = process.env.STP_PLATFORM_URL || 'http://localhost:8081'
const USER = process.env.STP_USER || 'sysadmin'
const PASS = process.env.STP_PASS || 'admin123'
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`) }

function findChromium() {
  const root = path.join(process.env.LOCALAPPDATA || '', 'ms-playwright')
  const dirs = fs.existsSync(root) ? fs.readdirSync(root).filter(d => /^chromium-\d+$/.test(d)).sort().reverse() : []
  for (const d of dirs) {
    const exe = path.join(root, d, 'chrome-win64', 'chrome.exe')
    if (fs.existsSync(exe)) return exe
  }
  return null
}

const STEPS = [
  { text: '打开首页并点击登录按钮', status: 'success', ts: Date.now() - 3000 },
  { text: '在搜索框输入订单号', status: 'failure', ts: Date.now() - 2000 },
  { text: '点击查询', status: 'running', ts: Date.now() - 1000 },
]

;(async () => {
  const exe = findChromium()
  if (!exe) throw new Error('未找到完整版 chromium（ms-playwright/chromium-*/chrome-win64/chrome.exe）')
  fs.mkdirSync(OUT, { recursive: true })
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'stp-ext-'))
  const ctx = await chromium.launchPersistentContext(profile, {
    executablePath: exe,
    headless: true,
    ignoreDefaultArgs: ['--disable-extensions'],
    viewport: { width: 480, height: 760 },
    args: [`--disable-extensions-except=${EXT}`, `--load-extension=${EXT}`],
  })
  try {
    const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker', { timeout: 20000 })
    const extId = new URL(worker.url()).host
    check('MV3 service worker 启动', !!extId, extId)

    const page = await ctx.newPage()
    const errs = []
    page.on('pageerror', e => errs.push('pageerror: ' + e.message))
    await page.goto(`chrome-extension://${extId}/index.html`)
    await page.waitForSelector('#midscene-auth-overlay.active', { timeout: 30000 })
    await page.waitForTimeout(600)

    const login = async () => {
      await page.fill('#midscene-auth-platform-url', PLATFORM)
      await page.fill('#midscene-auth-username', USER)
      await page.fill('#midscene-auth-password', PASS)
      await page.click('#midscene-auth-login-btn')
      await page.waitForSelector('#midscene-project-dialog-overlay.active', { timeout: 20000 })
    }
    const pickProject = async () => {
      await page.waitForFunction(() => document.querySelectorAll('#midscene-proj-dialog-select option').length > 2, null, { timeout: 20000 })
      const val = await page.evaluate(() => Array.from(document.querySelectorAll('#midscene-proj-dialog-select option')).map(o => o.value).find(v => v && v !== '__CREATE_NEW__'))
      await page.selectOption('#midscene-proj-dialog-select', val)
      await page.click('#midscene-proj-dialog-confirm')
      await waitClosed('#midscene-project-dialog-overlay')
      return val
    }
    const isActive = sel => page.locator(sel).evaluate(el => el.classList.contains('active'))
    // 弹窗关闭后是 display:none，不能等「可见」，只等 active 类移除
    const waitClosed = sel => page.waitForFunction(id => !document.getElementById(id).classList.contains('active'), sel.slice(1))
    const shot = name => page.screenshot({ path: path.join(OUT, name) })

    // ── 登录页（浅 / 深） ──
    check('登录遮罩初始显示、无关闭按钮', await page.locator('#midscene-auth-card .stp-dialog-close').count() === 0)
    await shot('plugin-live-auth.png')
    await page.emulateMedia({ colorScheme: 'dark' })
    await page.waitForTimeout(300)
    await shot('plugin-live-dark-auth.png')
    await page.emulateMedia({ colorScheme: 'light' })

    // ── 登录 → 项目弹窗 ──
    await login()
    check('登录成功进入项目选择', await isActive('#midscene-project-dialog-overlay'))
    await page.waitForTimeout(450)
    await shot('plugin-live-project.png')

    // ── 选项目 → 就绪 ──
    const pid = await pickProject()
    check('选择项目后进入就绪态（显示用户与登出按钮）', !!pid && await page.locator('#midscene-logout-btn').isVisible(), `project=${pid}`)

    // ── 导出弹窗（真实步骤日志 + 真实接口数据） ──
    await page.evaluate(([id, steps]) => localStorage.setItem('midscene_step_log', JSON.stringify({ [id]: steps })), [pid, STEPS])
    await page.click('#midscene-export-btn')
    await page.waitForSelector('#midscene-modal-overlay.active')
    await page.waitForFunction(() => document.querySelectorAll('.midscene-step-item').length === 3, null, { timeout: 10000 })
    const stepInfo = await page.evaluate(() => Array.from(document.querySelectorAll('.midscene-step-item')).map(el => ({ checked: el.querySelector('.midscene-step-checkbox').checked, text: el.querySelector('.midscene-step-text').textContent.trim() })))
    check('步骤列表按状态渲染：失败不勾选、成功与进行中默认勾选', stepInfo[0].checked && !stepInfo[1].checked && stepInfo[2].checked, JSON.stringify(stepInfo.map(s => s.checked)))
    await page.waitForFunction(() => document.querySelectorAll('#midscene-directory-select option').length > 1, null, { timeout: 15000 })
    const dirCount = await page.locator('#midscene-directory-select option').count()
    check('项目目录来自平台接口', dirCount > 1, `options=${dirCount}`)
    await page.waitForTimeout(450)
    await shot('plugin-live-export.png')

    await page.check('input[name="midscene-login-type"][value="local"]')
    await page.waitForFunction(() => document.querySelectorAll('#midscene-login-role-select option').length > 1, null, { timeout: 15000 })
    const roleTexts = await page.locator('#midscene-login-role-select option').allTextContents()
    check('登录角色来自平台接口、新建项无 emoji', roleTexts.length > 1 && roleTexts.every(t => !/[\u{1F300}-\u{1FAFF}]/u.test(t)), roleTexts.join(' | '))
    await page.selectOption('#midscene-login-role-select', '__NEW__')
    await page.waitForSelector('#midscene-new-login-group', { state: 'visible' })
    await page.click('#midscene-add-extra-step')
    await page.click('#midscene-add-extra-step')
    const extraRows = await page.locator('#midscene-extra-steps-container > *').count()
    check('新增补充步骤动态行可创建', extraRows === 2, `rows=${extraRows}`)
    await page.locator('#midscene-new-login-group').scrollIntoViewIfNeeded()
    await page.waitForTimeout(300)
    await shot('plugin-live-export-login.png')

    // ── 深色：工具栏 + 导出弹窗 ──
    await page.emulateMedia({ colorScheme: 'dark' })
    await page.evaluate(() => { document.getElementById('midscene-modal-body').scrollTop = 0 })
    await page.waitForTimeout(300)
    await shot('plugin-live-dark-export.png')
    await page.click('#midscene-modal-close')
    check('导出弹窗右上角关闭生效', !(await isActive('#midscene-modal-overlay')))
    await page.waitForTimeout(300)
    await shot('plugin-live-dark-toolbar.png')
    await page.emulateMedia({ colorScheme: 'light' })

    // ── 随机数弹窗 ──
    await page.click('#midscene-random-btn')
    await page.waitForSelector('#midscene-random-overlay.active')
    check('随机数弹窗打开即生成预览', /^\d+$/.test(await page.locator('#midscene-random-result').textContent()))
    await page.click('#midscene-random-close')
    check('随机数弹窗右上角关闭生效', !(await isActive('#midscene-random-overlay')))

    // ── 清空：确认弹窗 取消 / 确定 ──
    const logBefore = await page.evaluate(() => localStorage.getItem('midscene_step_log'))
    await page.click('#midscene-clear-btn')
    await page.waitForSelector('#midscene-confirm-overlay.active')
    check('清空弹出确认框（标题 + 危险色）', (await page.locator('#midscene-confirm-title').textContent()) === '清除历史步骤' && await page.locator('#midscene-confirm-overlay.danger').count() === 1)
    check('危险操作默认聚焦「取消」', await page.evaluate(() => document.activeElement && document.activeElement.id) === 'midscene-confirm-cancel')
    await page.waitForTimeout(450)
    await shot('plugin-live-confirm.png')
    await page.click('#midscene-confirm-cancel')
    check('取消后关闭且步骤日志保留', !(await isActive('#midscene-confirm-overlay')) && (await page.evaluate(() => localStorage.getItem('midscene_step_log'))) === logBefore)
    await page.click('#midscene-clear-btn')
    await page.waitForSelector('#midscene-confirm-overlay.active')
    await page.click('#midscene-confirm-ok')
    await waitClosed('#midscene-confirm-overlay')
    check('确定后步骤日志清空', (await page.evaluate(() => localStorage.getItem('midscene_step_log'))) === '{}')

    // ── 登出：Esc / 取消 / 确定 ──
    await page.click('#midscene-logout-btn')
    await page.waitForSelector('#midscene-confirm-overlay.active')
    await page.keyboard.press('Escape')
    check('Esc 关闭确认框且仍为登录态', !(await isActive('#midscene-confirm-overlay')) && (await page.evaluate(() => localStorage.getItem('midscene_auth_token'))) !== null)
    await page.click('#midscene-logout-btn')
    await page.waitForSelector('#midscene-confirm-overlay.active')
    await page.click('#midscene-confirm-close')
    check('确认框右上角关闭 = 取消', !(await isActive('#midscene-confirm-overlay')) && await page.locator('#midscene-logout-btn').isVisible())
    await page.click('#midscene-logout-btn')
    await page.waitForSelector('#midscene-confirm-overlay.active')
    await page.click('#midscene-confirm-ok')
    await page.waitForSelector('#midscene-auth-overlay.active')
    check('确定后回到登录页、token 清除', (await page.evaluate(() => localStorage.getItem('midscene_auth_token'))) === null)

    // ── 项目弹窗：右上角关闭 = 回登录页 ──
    await login()
    await page.click('#midscene-proj-dialog-close')
    check('项目弹窗右上角关闭回到登录页', !(await isActive('#midscene-project-dialog-overlay')) && await isActive('#midscene-auth-overlay'))

    // ── 创建项目失败：弹窗内就地报错（拦截请求，不真正创建） ──
    await login()
    await page.waitForFunction(() => document.querySelectorAll('#midscene-proj-dialog-select option').length > 2, null, { timeout: 20000 })
    await page.selectOption('#midscene-proj-dialog-select', '__CREATE_NEW__')
    await page.fill('#midscene-proj-dialog-new-input', 'ui-motion-probe')
    let blocked = 0
    await page.route('**/api/platform/projects', async route => {
      if (route.request().method() === 'POST') { blocked++; await route.abort() } else await route.continue()
    })
    await page.click('#midscene-proj-dialog-confirm')
    await page.waitForSelector('#midscene-proj-dialog-error.show', { timeout: 15000 })
    const errText = await page.locator('#midscene-proj-dialog-error').textContent()
    check('创建项目失败改为弹窗内就地报错（无原生 alert）', blocked === 1 && /网络错误/.test(errText), errText)
    await page.waitForTimeout(300)
    await shot('plugin-live-project-error.png')
    await page.unroute('**/api/platform/projects')

    check('全程无页面脚本异常', errs.length === 0, errs.slice(0, 5).join(' | '))
  } catch (e) {
    // 失败现场：截图 + 各弹窗状态 + 脚本异常，便于定位
    const page = ctx.pages().find(p => p.url().startsWith('chrome-extension://'))
    if (page) {
      console.log('STATE ' + await page.evaluate(() => Array.from(document.querySelectorAll('[id$="-overlay"]')).map(el => `${el.id}=${el.className || '-'}`).join(' ') + ' active=' + (document.activeElement && (document.activeElement.id || document.activeElement.tagName))).catch(() => 'n/a'))
    }
    throw e
  } finally {
    await ctx.close().catch(() => {})
    try { fs.rmSync(profile, { recursive: true, force: true }) } catch {}
  }
  const passed = results.filter(r => r.ok).length
  console.log(`\n${passed}/${results.length} PASS`)
  process.exit(passed === results.length ? 0 : 1)
})().catch(e => { console.error('LIVE ERROR', e.message.split('\n')[0]); process.exit(2) })
