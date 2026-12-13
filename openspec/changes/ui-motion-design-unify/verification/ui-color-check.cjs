// 平台前端颜色令牌回归：硬编码颜色迁移到设计令牌后，核对令牌已生效、代码区统一为同一套深色主题、各页面无脚本错误。
// 用法（仓库根目录）：node openspec/changes/ui-motion-design-unify/verification/ui-color-check.cjs
// 前置：前端开发服务器与本地 platform 已启动；账号为本地开发默认的 sysadmin；只读操作，不保存用例。
const path = require('path')
const fs = require('fs')
const { chromium } = require('../../../../execute-service/node_modules/playwright')

const BASE = 'http://localhost:3000'
const ROOT = path.resolve(__dirname, '../../../../frontend/src')
const OUT = path.join(__dirname, 'screenshots')
const CASE_ID = '2128679488178868225'
// 本地库未必有带录制脚本的用例：拦截详情接口注入一段示例脚本，脚本面板才会挂载 CodeMirror（不改数据库）
const SAMPLE_SCRIPT = `import { test, expect } from '@playwright/test'

// 录制脚本：由平台自动生成
test('ds登录测试', async ({ page }) => {
  await page.goto('http://localhost:3000/#/login')
  const title = await page.title()
  await page.getByRole('button', { name: '登录' }).click()
  expect(title.length).toBeGreaterThan(0)
})
`
const results = []
const errs = []
let page = null
let navLog = []
const NAV_LOG = process.argv.includes('--nav-log')
const check = (name, ok, detail = '') => { results.push({ name, ok }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`) }

/** 递归收集前端源码里引用到的自定义令牌（不含 Element 的 --el-*） */
function collectUsedTokens(dir, set = new Set()) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name)
    if (e.isDirectory()) collectUsedTokens(p, set)
    else if (/\.(vue|scss|ts)$/.test(e.name) && !/\.test\.ts$/.test(e.name)) {
      // 排除 code-theme.ts 里拼接出来的 `var(--code-${name})`
      for (const m of fs.readFileSync(p, 'utf8').replace(/var\(--code-\$\{name\}\)/g, '').matchAll(/var\((--(?!el-)[a-z0-9-]+)/g)) set.add(m[1])
    }
  }
  return set
}

;(async () => {
  fs.mkdirSync(OUT, { recursive: true })
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  page = await ctx.newPage()
  if (NAV_LOG) {
    // 排障用（--nav-log）：给 history API 打桩并输出调用栈，定位是谁改了地址
    await ctx.addInitScript(() => {
      const wrap = name => {
        const orig = history[name]
        history[name] = function (...args) {
          console.log('[hist] ' + name + ' ' + String(args[0] instanceof Object ? args[0].path || args[2] : args[0]) + ' @ ' + new Error().stack.split('\n').slice(2, 5).map(s => s.trim().slice(0, 70)).join(' | '))
          return orig.apply(this, args)
        }
      }
      ;['pushState', 'replaceState', 'go', 'back', 'forward'].forEach(wrap)
    })
  }
  page.on('pageerror', e => errs.push(e.message))
  // 导航事件流水：偶发失败时用来还原「谁把页面带回了首页」
  const t0 = Date.now()
  page.on('framenavigated', f => { if (f === page.mainFrame()) navLog.push(`${Date.now() - t0}ms navigated ${f.url().slice(-48)}`) })
  page.on('request', r => { if (/\/api\/platform\/cases\/\d+/.test(r.url())) navLog.push(`${Date.now() - t0}ms request ${r.url().slice(-40)}`) })
  page.on('console', m => { if (m.text().startsWith('[hist]')) navLog.push(`${Date.now() - t0}ms ${m.text()}`) })
  page.on('console', m => { if (m.type() === 'error') errs.push(m.text()) })
  const login = await ctx.request.post(`${BASE}/api/platform/auth/login`, { data: { username: 'sysadmin', password: 'admin123' } })
  check('login', login.status() === 200, String(login.status()))

  await page.goto(`${BASE}/#/home`)
  // MainLayout 在 router-view 之外渲染，菜单出现 ≠ 路由就绪；必须等路由页面挂载且网络空闲，
  // 否则站内跳转会和应用的首次路由解析赛跑，偶发被初始导航覆盖回 /home
  await page.waitForSelector('.page-view', { timeout: 30000 })
  await page.waitForLoadState('networkidle').catch(() => {})
  const token = name => page.evaluate(n => getComputedStyle(document.documentElement).getPropertyValue(n).trim(), name)
  // 站内跳转用 hash 赋值而不是 page.goto：窗口 load 之前发起「仅 hash 变化」的 goto 会被浏览器吞掉（偶发）
  const nav = async route => {
    await page.evaluate(r => { location.hash = r }, route)
    await page.waitForFunction(r => location.hash === '#' + r, route)
  }

  // ── 令牌完整性：源码引用到的自定义令牌必须在 :root 上有定义 ──
  const used = [...collectUsedTokens(ROOT)]
  const missing = []
  for (const name of used) if (!(await token(name))) missing.push(name)
  check('源码引用的自定义令牌全部有定义', missing.length === 0, `引用 ${used.length} 个，缺失：${missing.join(',') || '无'}`)
  const warn = await Promise.all(['--color-warning-soft', '--color-warning-soft-hover', '--color-warning-border', '--color-warning-text'].map(token))
  check('状态色四级衍生由品牌色派生（以 warning 为例）', warn.join(',') === '#fcf5ee,#f9ebdd,#f4dabf,#ae6a22', warn.join(','))
  check('代码区主题令牌已生成', (await token('--code-bg')) === '#0d1117' && (await token('--code-text')) === '#c9d6e4' && (await token('--code-syn-keyword')) === '#c678dd')

  // ── 详情页：脚本面板（CodeMirror）用代码区主题 ──
  await page.route(new RegExp(`/api/platform/cases/${CASE_ID}(\\?|$)`), async route => {
    navLog.push(`${Date.now() - t0}ms route-hit ${route.request().method()} ${route.request().url().slice(-40)}`)
    // 处理器里任何异常都必须落到 abort，否则请求悬挂、页面一直等不到详情。
    // 响应体必须显式给：沿用原响应的头会带上 content-encoding，和改写后的 JSON 对不上，浏览器解不出来
    try {
      const resp = await route.fetch()
      const json = await resp.json()
      json.script = SAMPLE_SCRIPT
      json.scriptStatus = 'RECORDED'
      await route.fulfill({ status: resp.status(), contentType: 'application/json', body: JSON.stringify(json) })
    } catch (e) {
      errs.push(`拦截处理器异常 ${route.request().method()} ${route.request().url()} :: ${String(e && e.message).slice(0, 200)}`)
      await route.abort().catch(() => {})
    }
  })
  await nav(`/detail/${CASE_ID}`)
  await page.waitForSelector('.desc-foot .stat', { timeout: 30000 })
  await page.locator('.tab', { hasText: 'Playwright 脚本' }).first().click()
  await page.waitForSelector('.ide .cm-editor', { timeout: 15000 })
  await page.waitForTimeout(800)
  const cm = await page.locator('.ide .cm-editor').first().evaluate(el => {
    const cs = getComputedStyle(el)
    const g = el.querySelector('.cm-gutters')
    return { bg: cs.backgroundColor, color: cs.color, gutterBg: g ? getComputedStyle(g).backgroundColor : null, gutterColor: g ? getComputedStyle(g).color : null }
  })
  check('代码编辑器底色 / 文字 / 行号取自 --code-* 令牌', cm.bg === 'rgb(13, 17, 23)' && cm.gutterBg === 'rgb(13, 17, 23)' && cm.color === 'rgb(201, 214, 228)' && cm.gutterColor === 'rgb(93, 107, 125)', JSON.stringify(cm))
  const syntax = await page.evaluate(() => {
    const palette = new Set()
    for (const el of document.querySelectorAll('.ide .cm-editor .cm-line span')) palette.add(getComputedStyle(el).color)
    return [...palette]
  })
  check('语法高亮生效（关键字 / 字符串 / 注释等多种语法色）', syntax.length >= 4, syntax.join(' '))
  const ide = await page.locator('.ide').evaluate(el => getComputedStyle(el).backgroundColor)
  check('脚本面板 IDE 底色与编辑器同源（--code-bg）', ide === 'rgb(13, 17, 23)', ide)
  await page.screenshot({ path: path.join(OUT, 'ui-color-detail-script.png'), clip: { x: 720, y: 60, width: 720, height: 620 } })

  // ── 替换预览弹窗（ResolvedPreview） ──
  const previewBtn = page.locator('.el-button', { hasText: '替换预览' }).first()
  if (await previewBtn.count()) {
    await previewBtn.click()
    await page.waitForSelector('.preview-dialog', { timeout: 10000 })
    await page.waitForTimeout(600)
    const rp = await page.locator('.rp').first().evaluate(el => ({ bg: getComputedStyle(el).backgroundColor, border: getComputedStyle(el).borderColor }))
    check('替换预览卡片底色 / 边框取自令牌', rp.bg === 'rgb(255, 255, 255)' && rp.border === 'rgb(216, 220, 229)', JSON.stringify(rp))
    await page.screenshot({ path: path.join(OUT, 'ui-color-resolved-preview.png') })
    await page.keyboard.press('Escape')
  }

  // ── 各页面可正常渲染（截图留档） ──
  for (const [route, name, wait] of [
    ['/create', 'create', '.create-card'],
    ['/cases', 'cases', '.el-table'],
    ['/reports', 'reports', '.el-card, .el-table, .el-empty'],
    ['/plans', 'plans', '.el-card, .el-table, .el-empty'],
    ['/home', 'home', '.el-card'],
    ['/project-settings', 'project-settings', '.el-card, .el-form'],
    ['/config', 'config', '.el-card, .el-form'],
  ]) {
    await nav(route)
    await page.waitForSelector(wait, { timeout: 30000 }).catch(() => {})
    await page.waitForTimeout(900)
    await page.screenshot({ path: path.join(OUT, `ui-color-${name}.png`) })
  }

  // ── 首页图表（ECharts 画在 canvas 上，var() 不生效）：图例与折线里应出现品牌成功色 / 危险色像素 ──
  await nav('/home')
  await page.waitForSelector('.page-view canvas', { timeout: 30000 })
  await page.waitForTimeout(1500)
  const pixels = await page.evaluate(() => {
    const count = { success: 0, danger: 0, legacy: 0 }
    for (const c of document.querySelectorAll('.page-view canvas')) {
      const ctx = c.getContext('2d')
      if (!ctx || !c.width || !c.height) continue
      const d = ctx.getImageData(0, 0, c.width, c.height).data
      for (let i = 0; i < d.length; i += 4) {
        if (d[i + 3] !== 255) continue
        if (d[i] === 46 && d[i + 1] === 158 && d[i + 2] === 110) count.success++
        else if (d[i] === 214 && d[i + 1] === 69 && d[i + 2] === 69) count.danger++
        else if ((d[i] === 103 && d[i + 1] === 194 && d[i + 2] === 58) || (d[i] === 245 && d[i + 1] === 108 && d[i + 2] === 108)) count.legacy++
      }
    }
    return count
  })
  check('图表取品牌状态色：画布含成功色与危险色像素，且无 Element 旧红绿', pixels.success > 0 && pixels.danger > 0 && pixels.legacy === 0, JSON.stringify(pixels))

  const pageErrs = errs.filter(e => !/favicon|ResizeObserver/.test(e))
  check('全程无页面错误', pageErrs.length === 0, pageErrs.slice(0, 4).join(' || ').slice(0, 400))
  console.log(`\n${results.filter(r => r.ok).length}/${results.length} PASS`)
  if (NAV_LOG) console.log('NAV LOG\n  ' + navLog.join('\n  '))
  await browser.close()
  process.exit(results.every(r => r.ok) ? 0 : 1)
})().catch(async e => {
  console.error('CHECK ERROR', e.message.split('\n')[0])
  console.log('AT ' + e.stack.split('\n').slice(1, 4).join(' <- '))
  if (page) {
    // 失败现场：当前路由、页面根节点状态，区分「页面没渲染」与「等待条件写错」
    console.log('SCENE ' + await page.evaluate(() => JSON.stringify({ hash: location.hash, pageView: document.querySelector('.page-view') ? document.querySelector('.page-view').className : null, stat: document.querySelectorAll('.desc-foot .stat').length, body: document.body.innerText.replace(/\s+/g, ' ').slice(0, 240) })).catch(() => 'n/a'))
    await page.screenshot({ path: path.join(OUT, 'ui-color-error.png') }).catch(() => {})
  }
  console.log('PAGE ERRORS ' + errs.slice(0, 6).join(' || ').slice(0, 900))
  console.log('NAV LOG\n  ' + navLog.join('\n  '))
  console.log(`${results.filter(r => r.ok).length}/${results.length} PASS (aborted)`)
  process.exit(2)
})
