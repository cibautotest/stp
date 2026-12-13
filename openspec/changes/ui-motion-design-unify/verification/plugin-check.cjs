// 插件界面回归：渲染 index.html（屏蔽业务脚本），逐个显示定制弹窗并截图、核对令牌生效；浅色 / 深色各跑一遍。
// 用法（仓库根目录）：node openspec/changes/ui-motion-design-unify/verification/plugin-check.cjs
const fs = require('fs')
const path = require('path')
const { chromium } = require('../../../../execute-service/node_modules/playwright')

const HTML = 'file:///' + path.resolve(__dirname, '../../../../测试用例可视化插件-v1.92/index.html').replace(/\\/g, '/')
const OUT = path.join(__dirname, 'screenshots')
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`) }

const overlays = ['#midscene-modal-overlay', '#midscene-urlconfig-overlay', '#midscene-random-overlay', '#midscene-auth-overlay', '#midscene-project-dialog-overlay', '#midscene-confirm-overlay']
const show = (page, id) => page.addStyleTag({ content: `${overlays.filter(o => o !== id).join(',\n')} { display: none !important; }\n${id} { display: flex !important; }` })

;(async () => {
  fs.mkdirSync(OUT, { recursive: true })
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  for (const scheme of ['light', 'dark']) {
    const tag = scheme === 'dark' ? '-dark' : ''
    const ctx = await browser.newContext({ viewport: { width: 820, height: 720 }, colorScheme: scheme })
    const page = await ctx.newPage()
    await page.route('**/*.js', route => route.abort())
    await page.goto(HTML)
    await page.addStyleTag({ content: '#root{display:none!important} body{min-height:80px}' })

    // 工具栏
    const exportBtn = await page.locator('#midscene-export-btn').evaluate(el => getComputedStyle(el))
    const primary = scheme === 'dark' ? 'rgb(110, 134, 255)' : 'rgb(77, 107, 254)'
    check(`[${scheme}] 主按钮底色 = 主色令牌（深色下取提亮值）`, exportBtn.backgroundColor === primary, exportBtn.backgroundColor)
    check(`[${scheme}] 主按钮圆角 6px、字号 12px`, exportBtn.borderRadius === '6px' && exportBtn.fontSize === '12px', `${exportBtn.borderRadius} ${exportBtn.fontSize}`)
    const font = await page.evaluate(() => getComputedStyle(document.body).fontFamily)
    check(`[${scheme}] 字体栈与平台一致`, /system-ui/.test(font) && /PingFang SC/.test(font), font.slice(0, 80))
    const title = await page.locator('#midscene-toolbar .toolbar-title').evaluate(el => getComputedStyle(el).color)
    const toolbarBg = await page.locator('#midscene-toolbar').evaluate(el => getComputedStyle(el).backgroundColor)
    const lum = c => c.match(/\d+/g).slice(0, 3).reduce((s, v) => s + Number(v), 0)
    check(`[${scheme}] 工具栏标题与底色对比充足`, Math.abs(lum(title) - lum(toolbarBg)) > 300, `${title} on ${toolbarBg}`)
    // 工具栏按钮：文字与自身底色的 WCAG 对比度 ≥ 3
    const contrast = rgb => {
      const [r, g, b] = rgb.match(/\d+/g).slice(0, 3).map(Number).map(v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 })
      return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
    for (const btn of ['#midscene-random-btn', '#midscene-clear-btn', '#midscene-export-btn']) {
      const cs = await page.locator(btn).evaluate(el => ({ fg: getComputedStyle(el).color, bg: getComputedStyle(el).backgroundColor }))
      const [l1, l2] = [contrast(cs.fg), contrast(cs.bg)].sort((a, b) => b - a)
      check(`[${scheme}] ${btn} 文字对比度 ≥ 3`, (l1 + 0.05) / (l2 + 0.05) >= 3, `${cs.fg} on ${cs.bg} ratio=${((l1 + 0.05) / (l2 + 0.05)).toFixed(2)}`)
    }
    await page.waitForTimeout(450)
    await page.screenshot({ path: path.join(OUT, `plugin${tag}-toolbar.png`), clip: { x: 0, y: 0, width: 820, height: 48 } })

    // 导出弹窗
    await show(page, '#midscene-modal-overlay')
    await page.addStyleTag({ content: '#midscene-new-login-group,#midscene-login-role-group,#midscene-login-cache-hint{display:block!important}' })
    await page.evaluate(() => {
      const box = document.getElementById('midscene-steps-container')
      box.innerHTML = [1, 2, 3].map(i => `<div class="midscene-step-item${i === 2 ? ' checked' : ''}"><input type="checkbox" class="midscene-step-checkbox"${i === 2 ? ' checked' : ''}><span class="midscene-step-status">✓</span><span class="midscene-step-text">在对话框中输入第 ${i} 条内容</span></div>`).join('')
    })
    const input = await page.locator('#midscene-case-name').evaluate(el => getComputedStyle(el))
    check(`[${scheme}] 输入框圆角 8px`, input.borderRadius === '8px', input.borderRadius)
    const card = await page.locator('#midscene-modal').evaluate(el => ({ r: getComputedStyle(el).borderRadius, a: getComputedStyle(el).animationName }))
    check(`[${scheme}] 弹窗圆角 12px + 出现动画`, card.r === '12px' && card.a === 'stp-pop', `${card.r} ${card.a}`)
    const step = await page.locator('.midscene-step-item').first().evaluate(el => getComputedStyle(el).animationName)
    check(`[${scheme}] 步骤项插入动画`, step === 'stp-fade', step)
    const required = await page.locator('.stp-required').first().evaluate(el => getComputedStyle(el).color)
    check(`[${scheme}] 必填星号用危险色令牌`, required === (scheme === 'dark' ? 'rgb(239, 114, 114)' : 'rgb(214, 69, 69)'), required)
    await page.waitForTimeout(450)
    await page.screenshot({ path: path.join(OUT, `plugin${tag}-export-modal.png`) })

    for (const [id, file, closable] of [['#midscene-urlconfig-overlay', 'urlconfig', true], ['#midscene-random-overlay', 'random', true], ['#midscene-project-dialog-overlay', 'project', true], ['#midscene-auth-overlay', 'auth', false], ['#midscene-confirm-overlay', 'confirm', true]]) {
      await show(page, id)
      const cardId = id.replace('-overlay', '-card')
      const info = await page.locator(cardId).evaluate(el => {
        const cs = getComputedStyle(el)
        const footer = el.querySelector('.stp-dialog-footer')
        const close = el.querySelector('.stp-dialog-close')
        return {
          r: cs.borderRadius, bg: cs.backgroundColor, a: cs.animationName, pad: cs.padding, align: cs.textAlign,
          header: !!el.querySelector('.stp-dialog-header'), body: !!el.querySelector('.stp-dialog-body'),
          footerAlign: footer ? getComputedStyle(footer).justifyContent : null,
          closeSize: close ? [close.offsetWidth, close.offsetHeight] : null,
        }
      })
      const darkBg = scheme === 'dark' ? info.bg !== 'rgb(255, 255, 255)' : info.bg === 'rgb(255, 255, 255)'
      check(`[${scheme}] ${file} 弹窗：圆角 12px、底色随主题、出现动画`, info.r === '12px' && darkBg && info.a === 'stp-pop', `${info.r} ${info.bg} ${info.a}`)
      const skeleton = info.header && info.body && info.pad === '0px' && info.align === 'left' && !!info.footerAlign && (closable ? info.closeSize?.join('x') === '28x28' : info.closeSize === null)
      check(`[${scheme}] ${file} 弹窗骨架：标题栏 / 内容 / 底部按钮，左对齐，${closable ? '28px 关闭按钮' : '登录遮罩无关闭按钮'}`, skeleton, JSON.stringify(info))
      if (file === 'confirm') {
        const okColor = await page.locator('#midscene-confirm-ok').evaluate(el => getComputedStyle(el).backgroundColor)
        check(`[${scheme}] 确认弹窗危险操作按钮 = 危险色令牌`, okColor === (scheme === 'dark' ? 'rgb(239, 114, 114)' : 'rgb(214, 69, 69)'), okColor)
      }
      await page.waitForTimeout(450)
      await page.screenshot({ path: path.join(OUT, `plugin${tag}-${file}.png`) })
    }
    await ctx.close()
  }
  await browser.close()
  console.log(`\n${results.filter(r => r.ok).length}/${results.length} PASS`)
})().catch(e => { console.error('CHECK ERROR', e.message); process.exit(2) })
