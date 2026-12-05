// AI 优化采纳率界面回归（P8 复审修复后）：侧边栏分组（li / 空格键 / 本地记忆）、首页采纳率卡片、详情气泡。
// 用法（仓库根目录）：node openspec/changes/ai-optimize-adoption/verification/adoption-ui-check.cjs [frontendBaseUrl]
// 前置：前端开发服务器已启动、本地 platform 可用；账号为本地开发默认的 sysadmin。
// 详情页只读打开，不保存。截图写到本目录的 screenshots/。CASE_ID 换成环境里任意一个已存在的用例。
const path = require('path')
const { chromium } = require('../../../../execute-service/node_modules/playwright')

const BASE = process.argv[2] || 'http://localhost:3000'
const OUT = path.join(__dirname, 'screenshots')
const CASE_ID = '2128679488178868225'
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`) }

;(async () => {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  const page = await ctx.newPage()
  const errs = []
  page.on('pageerror', e => errs.push(e.message))
  page.on('console', m => { if (m.type() === 'error') errs.push(m.text()) })
  const login = await ctx.request.post(`${BASE}/api/platform/auth/login`, { data: { username: 'sysadmin', password: 'admin123' } })
  check('login', login.status() === 200, String(login.status()))

  await page.goto(`${BASE}/#/home`)
  await page.waitForSelector('.adopt-banner', { timeout: 30000 })
  await page.waitForTimeout(800)
  const banner = (await page.locator('.adopt-banner').innerText()).replace(/\s+/g, ' ').slice(0, 160)
  check('home adoption banner renders', /AI 优化采纳率/.test(banner), banner)
  check('home 7-day bars', await page.locator('.adopt-day').count() === 7, String(await page.locator('.adopt-day').count()))
  await page.screenshot({ path: `${OUT}/p8-home-banner.jpg`, type: 'jpeg', quality: 85 })

  // 侧边栏：回到默认（只展开工作台）再看
  await page.evaluate(() => localStorage.removeItem('stp.sidebar.groups'))
  await page.reload()
  await page.waitForSelector('.menu-group-title', { timeout: 30000 })
  await page.waitForTimeout(600)
  const titles = page.locator('.menu-group-title')
  check('sidebar has 5 group titles, rendered as <li>', await titles.count() === 5 && await titles.first().evaluate(el => el.tagName) === 'LI',
    `${await titles.count()} tag=${await titles.first().evaluate(el => el.tagName)}`)
  const visibleItems = () => page.locator('.el-menu-item:visible').allInnerTexts()
  check('sidebar default: only workbench expanded', JSON.stringify(await visibleItems()) === JSON.stringify(['首页', '创建测试']), JSON.stringify(await visibleItems()))
  const assets = page.locator('.menu-group-title', { hasText: '测试资产' })
  await assets.click()
  await page.waitForTimeout(400)
  check('click expands group', (await visibleItems()).includes('用例管理'), JSON.stringify(await visibleItems()))
  await assets.focus()
  await page.keyboard.press('Space')
  await page.waitForTimeout(400)
  check('Space key collapses group', JSON.stringify(await visibleItems()) === JSON.stringify(['首页', '创建测试']), JSON.stringify(await visibleItems()))
  await assets.focus()
  await page.keyboard.press('Enter')
  await page.waitForTimeout(400)
  check('Enter key expands group', (await visibleItems()).includes('用例管理'))
  await page.reload()
  await page.waitForSelector('.menu-group-title', { timeout: 30000 })
  await page.waitForTimeout(800)
  check('open state persists after reload', (await visibleItems()).includes('用例管理'), JSON.stringify(await visibleItems()))
  await page.evaluate(() => localStorage.removeItem('stp.sidebar.groups'))
  await page.screenshot({ path: `${OUT}/p8-sidebar-groups.jpg`, type: 'jpeg', quality: 85 })

  // 详情气泡（只读，不保存）
  try {
    await page.goto(`${BASE}/#/detail/${CASE_ID}`)
    await page.waitForSelector('.desc-steps', { timeout: 30000 })
    await page.waitForTimeout(800)
    const bubbles = await page.locator('.desc-steps .bubble').count()
    const unknownTags = await page.locator('.desc-steps .bubble-method', { hasText: 'AI 操作' }).count()
    check('detail bubbles shown, unknown methods not labelled as AI 操作', bubbles > 0 && unknownTags === 0, `bubbles=${bubbles} aiActTags=${unknownTags}`)
  } catch (e) { check('detail bubbles', false, e.message.split('\n')[0]) }

  // 窄屏：采纳率卡片换行不溢出
  await page.setViewportSize({ width: 1100, height: 800 })
  await page.goto(`${BASE}/#/home`)
  await page.waitForSelector('.adopt-banner', { timeout: 30000 })
  await page.waitForTimeout(800)
  const overflow = await page.locator('.adopt-banner').evaluate(el => el.scrollWidth - el.clientWidth)
  check('home banner does not overflow at 1100px', overflow <= 1, `overflowPx=${overflow}`)
  await page.screenshot({ path: `${OUT}/p8-home-banner-1100.jpg`, type: 'jpeg', quality: 85 })

  const pageErrs = errs.filter(e => !/favicon|ResizeObserver/.test(e))
  console.log(`\n${results.filter(r => r.ok).length}/${results.length} PASS | page errors: ${pageErrs.length}`)
  pageErrs.slice(0, 6).forEach(e => console.log('  ERR ' + e.slice(0, 240)))
  await browser.close()
})().catch(e => { console.error('CHECK ERROR', e.message); process.exit(2) })
