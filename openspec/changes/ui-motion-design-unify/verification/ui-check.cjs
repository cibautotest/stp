// 平台前端界面回归：侧边栏分组动画 / 收起为图标栏 / 详情字数横排 / 登录方式管理弹窗 / 创建页登录表单。
// 用法（仓库根目录）：node openspec/changes/ui-motion-design-unify/verification/ui-check.cjs
// 前置：前端开发服务器与本地 platform 已启动；账号为本地开发默认的 sysadmin；只读操作，不保存用例。
const path = require('path')
const { chromium } = require('../../../../execute-service/node_modules/playwright')

const BASE = 'http://localhost:3000'
const OUT = path.join(__dirname, 'screenshots')
const CASE_ID = '2128679488178868225'
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`)
}

;(async () => {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  const page = await ctx.newPage()
  const errs = []
  page.on('pageerror', e => errs.push(e.message))
  page.on('console', m => { if (m.type() === 'error') errs.push(m.text()) })
  const login = await ctx.request.post(`${BASE}/api/platform/auth/login`, { data: { username: 'sysadmin', password: 'admin123' } })
  check('login', login.status() === 200, String(login.status()))

  // ── 侧边栏分组 ──
  await page.goto(`${BASE}/#/home`)
  await page.evaluate(() => localStorage.removeItem('stp.sidebar.groups'))
  await page.reload()
  await page.waitForSelector('.menu-group-title', { timeout: 30000 })
  await page.waitForTimeout(800)
  // 侧边栏在 router-view 之外渲染，出现 ≠ 路由就绪：等路由页面挂载且网络空闲，后续站内跳转才不会和首次路由解析赛跑
  await page.waitForSelector('.page-view', { timeout: 30000 })
  await page.waitForLoadState('networkidle').catch(() => {})
  const groupOf = title => page.locator('.menu-group-title', { hasText: title })
  const itemsOf = title => groupOf(title).locator('xpath=following-sibling::*[1]')
  const assets = groupOf('测试资产')
  const wrapper = itemsOf('测试资产')
  const before = await wrapper.evaluate(el => el.getBoundingClientRect().height)
  await assets.click()
  await page.waitForTimeout(100)
  const mid = await wrapper.evaluate(el => el.getBoundingClientRect().height)
  const midMax = await wrapper.evaluate(el => el.style.maxHeight)
  await page.waitForTimeout(500)
  const after = await wrapper.evaluate(el => el.getBoundingClientRect().height)
  check('分组展开有高度过渡（收起 0 → 中间态 → 展开）', before === 0 && mid > 0 && mid < after && after > 40, `before=${before} mid=${mid} after=${after} midMaxHeight=${midMax}`)
  const caret = await assets.locator('.group-caret').evaluate(el => getComputedStyle(el).transform)
  check('展开后箭头旋转 90°', /^matrix\(0, 1, -?0, 0, 0, 0\)|^matrix\(0, 1, 0, 0, 0, 0\)/.test(caret) || Math.abs(Number((caret.match(/matrix\(([^)]+)\)/) || [])[1]?.split(',')[1])) === 1, caret)
  const nextTitleTop = async () => groupOf('结果与分析').evaluate(el => el.getBoundingClientRect().top)
  await assets.click()
  await page.waitForTimeout(100)
  const collapsingTop = await nextTitleTop()
  await page.waitForTimeout(500)
  const collapsedTop = await nextTitleTop()
  check('分组收起时下方内容平滑上移', collapsingTop > collapsedTop + 10, `midTop=${collapsingTop} finalTop=${collapsedTop}`)
  await page.screenshot({ path: path.join(OUT, 'ui-sidebar-groups.png'), clip: { x: 0, y: 0, width: 240, height: 520 } })

  // ── 整体收起为图标栏 ──
  await page.locator('.collapse-btn').click()
  await page.waitForTimeout(700)
  const collapsedItems = page.locator('.el-menu-item:visible')
  const count = await collapsedItems.count()
  const textWidth = await collapsedItems.first().locator('span').first().evaluate(el => el.getBoundingClientRect().width).catch(() => 0)
  check('收起为图标栏：无分组标题、12 个图标项、无文字', await page.locator('.menu-group-title').count() === 0 && count === 12 && textWidth === 0, `items=${count} textWidth=${textWidth}`)
  await page.screenshot({ path: path.join(OUT, 'ui-sidebar-collapsed.png'), clip: { x: 0, y: 0, width: 200, height: 520 } })
  await page.locator('.collapse-btn').click()
  await page.waitForTimeout(600)
  check('再次展开：分组标题恢复', await page.locator('.menu-group-title').count() === 5)

  // ── 详情页 ──
  await page.goto(`${BASE}/#/detail/${CASE_ID}`)
  await page.waitForSelector('.desc-foot .stat', { timeout: 30000 })
  await page.waitForTimeout(800)
  const stat = await page.locator('.desc-foot .stat').evaluate(el => { const r = el.getBoundingClientRect(); return { w: r.width, h: r.height, text: el.textContent.trim() } })
  check('字数统计横排（宽度 > 高度，单行）', stat.w > stat.h * 1.5 && stat.h <= 22 && /^\d+ 行 · \d+ 字符$/.test(stat.text), JSON.stringify(stat))
  const actionCount = await page.locator('.desc-foot-actions .el-button').count()
  check('描述区操作按钮 3 个且都可见', actionCount === 3 && await page.locator('.desc-foot-actions .el-button:visible').count() === 3, String(actionCount))
  await page.screenshot({ path: path.join(OUT, 'ui-detail-desc.png'), clip: { x: 160, y: 60, width: 760, height: 420 } })

  // 气泡 ↔ 文本 切换
  const hasBubbles = await page.locator('.desc-steps .bubble').count()
  if (hasBubbles) {
    await page.locator('.desc-foot-btn').click()
    await page.waitForTimeout(600)
    check('切换为文本编辑', await page.locator('.desc-input').count() === 1 && await page.locator('.desc-steps').count() === 0)
    await page.locator('.desc-foot-btn').click()
    await page.waitForTimeout(600)
    check('切回步骤气泡', await page.locator('.desc-steps .bubble').count() === hasBubbles)
  }

  // 登录方式管理弹窗
  await page.locator('.login-chip').click()
  await page.waitForSelector('.login-dialog', { timeout: 10000 })
  await page.waitForTimeout(500)
  const label = await page.locator('.login-dialog .login-field-label').first().evaluate(el => { const r = el.getBoundingClientRect(); return { h: r.height, lines: el.getClientRects().length, text: el.textContent.trim() } })
  check('「绑定登录方式」标签单行不折行', label.text === '绑定登录方式' && label.h <= 22, JSON.stringify(label))
  await page.locator('.login-dialog .el-select').click()
  await page.waitForSelector('.el-select-dropdown__item:visible', { timeout: 5000 })
  await page.waitForTimeout(350)
  const newOpt = page.locator('.el-select-dropdown__item', { hasText: '新建登录方式' })
  check('下拉里有带图标的「新建登录方式…」', await newOpt.count() === 1 && await newOpt.locator('.login-option-new .el-icon').count() === 1)
  await page.screenshot({ path: path.join(OUT, 'ui-login-dialog-select.png') })
  await newOpt.click()
  await page.waitForTimeout(120)
  const formMid = await page.locator('.login-dialog .login-new-form').evaluate(el => el.getBoundingClientRect().height)
  await page.waitForTimeout(500)
  const formFull = await page.locator('.login-dialog .login-new-form').evaluate(el => { const cs = getComputedStyle(el); return { h: el.getBoundingClientRect().height, bg: cs.backgroundColor, r: cs.borderRadius } })
  check('选新建后表单卡片带高度过渡展开', formMid > 0 && formMid < formFull.h && formFull.h > 200, `mid=${formMid} full=${formFull.h}`)
  const labels = await page.locator('.login-dialog .login-new-form .login-field-label').allInnerTexts()
  check('表单字段：类型 / 登录网址 / 账号 / 密码 / 统一登录', ['类型', '登录网址', '账号', '密码', '统一登录'].every(l => labels.includes(l)), labels.join('|'))
  await page.keyboard.press('Escape')
  await page.waitForTimeout(400)
  const footer = await page.locator('.login-dialog .el-dialog__footer .el-button').allInnerTexts()
  check('底部按钮顺序：关闭 在前、主操作在后', footer.indexOf('关闭') < footer.length - 1 && footer.length >= 2, footer.join('|'))
  await page.screenshot({ path: path.join(OUT, 'ui-login-dialog.png') })
  await page.locator('.login-dialog .el-dialog__footer .el-button', { hasText: '关闭' }).click()
  await page.waitForTimeout(400)

  // ── 创建页：新建登录账号 ──
  await page.goto(`${BASE}/#/create`)
  await page.waitForSelector('.create-card', { timeout: 30000 })
  await page.waitForTimeout(600)
  const accountSelect = page.locator('.form-item:has(> label.form-label:has-text("登录账户")) .el-select')
  await accountSelect.click()
  await page.locator('.el-select-dropdown__item:visible', { hasText: '新建登录账号' }).first().click()
  await page.waitForTimeout(700)
  const createForm = await page.locator('.login-new-form').evaluate(el => { const cs = getComputedStyle(el); return { h: el.getBoundingClientRect().height, bg: cs.backgroundColor, r: cs.borderRadius, labels: [...el.querySelectorAll('.login-field-label')].map(l => l.textContent.trim()) } })
  check('创建页新建登录表单与详情弹窗同一套样式', createForm.h > 150 && createForm.bg === 'rgb(245, 246, 248)' && createForm.r === '8px' && createForm.labels.includes('登录类型'), JSON.stringify(createForm))
  await page.locator('.login-new-form').scrollIntoViewIfNeeded()
  await page.screenshot({ path: path.join(OUT, 'ui-create-login-form.png') })

  // ── 路由切换过渡 ──
  await page.goto(`${BASE}/#/cases`)
  await page.waitForSelector('.page-view .el-table', { timeout: 30000 })
  await page.waitForTimeout(600)
  await page.evaluate(() => document.querySelector('.page-view').setAttribute('data-probe', 'kept'))
  await page.evaluate(() => { location.hash = '/cases?probe=1' })
  await page.waitForTimeout(400)
  check('查询参数变化不重挂载页面（无闪烁）', await page.locator('.page-view[data-probe="kept"]').count() === 1)
  await page.evaluate(() => { location.hash = '/reports' })
  const samples = []
  for (let i = 0; i < 8; i++) {
    await page.waitForTimeout(45)
    samples.push(await page.evaluate(() => { const el = document.querySelector('.page-view'); return el ? getComputedStyle(el).opacity : 'none' }))
  }
  await page.waitForSelector('.page-view .el-table', { timeout: 30000 })
  await page.waitForTimeout(700)
  const routeFinal = await page.locator('.page-view').evaluate(el => ({ opacity: getComputedStyle(el).opacity, transform: getComputedStyle(el).transform, probe: el.hasAttribute('data-probe') }))
  check('路由切换有过渡（过程中出现淡出 / 淡入）并收敛到不透明、无位移', samples.some(s => s !== '1') && routeFinal.opacity === '1' && routeFinal.transform === 'none', `${samples.join(',')} → ${JSON.stringify(routeFinal)}`)
  check('路径变化后页面重挂载', routeFinal.probe === false)

  const pageErrs = errs.filter(e => !/favicon|ResizeObserver/.test(e))
  check('全程无页面错误', pageErrs.length === 0, pageErrs.slice(0, 4).join(' || ').slice(0, 400))
  console.log(`\n${results.filter(r => r.ok).length}/${results.length} PASS`)
  await browser.close()
})().catch(e => { console.error('CHECK ERROR', e.message.split('\n')[0]); console.log(`${results.filter(r => r.ok).length}/${results.length} PASS (aborted)`); process.exit(2) })
