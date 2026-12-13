// AI 优化采纳率接口回归（P8 复审修复后）：aiProduced 过滤 / 条件更新与幂等 / 归属校验 / 窗口 clamp。
// 用法（仓库根目录）：node openspec/changes/ai-optimize-adoption/verification/adoption-api-check.cjs [platformBaseUrl]
// 前置：本地 platform 已启动且加载新代码；AI 配置可用（会调用 2 次真实模型）。
// 账号为本地开发默认的 sysadmin；脚本会临时创建一个 general 用户并在结束时删除。
// 产生的 2 条 nlp_optimize_record 测试记录没有删除接口，需在库里软删除（见 evidence.md 6.2）。
const { request } = require('../../../../execute-service/node_modules/playwright')

const BASE = process.argv[2] || 'http://localhost:8081'
const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok }); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`) }
const jsonOf = async res => { try { return await res.json() } catch { return null } }
const optimizeIds = []

;(async () => {
  const admin = await request.newContext({ extraHTTPHeaders: { 'Content-Type': 'application/json' } })
  let res = await admin.post(`${BASE}/api/platform/auth/login`, { data: { username: 'sysadmin', password: 'admin123' } })
  check('login sysadmin', res.status() === 200, String(res.status()))

  res = await admin.get(`${BASE}/api/platform/projects`)
  const projects = await jsonOf(res)
  const list = Array.isArray(projects) ? projects : (projects?.items || projects?.records || projects?.data || projects?.list || [])
  const projectId = list[0]?.id
  check('project available', !!projectId, `status=${res.status()} count=${list.length}`)

  // 1) 透传行（【动态】）不算 AI 产出
  res = await admin.post(`${BASE}/api/platform/nlp/optimize`, {
    data: { nlp: '【动态】输入短信验证码 1234\n点击登录按钮', projectId, mode: 'rewrite', source: 'detail' }, timeout: 180000,
  })
  const opt = await jsonOf(res)
  check('optimize 200', res.status() === 200, `status=${res.status()} ${JSON.stringify(opt).slice(0, 160)}`)
  const id = opt?.optimizeId
  if (id) optimizeIds.push(id)
  check('optimize returns optimizeId', !!id, String(id))
  check('aiProduced flags: passthrough=false, ai=true', Array.isArray(opt?.steps) && opt.steps.length === 2 && opt.steps[0].aiProduced === false && opt.steps[1].aiProduced === true,
    JSON.stringify((opt?.steps || []).map(s => [s.instruction, s.aiProduced])))

  // 2) apply：分母只算 AI 步骤（1），原样保留 → 采纳 1
  const finalNlp = (opt?.steps || []).map(s => s.instruction).join('\n')
  res = await admin.post(`${BASE}/api/platform/nlp/${id}/adoption`, { data: { action: 'apply', finalNlp } })
  const applied = await jsonOf(res)
  check('apply: applied, aiStepCount=1, adoptedStepCount=1', res.status() === 200 && applied?.status === 'applied' && applied?.aiStepCount === 1 && applied?.adoptedStepCount === 1, JSON.stringify(applied))

  // 3) 重复上报：不覆盖
  res = await admin.post(`${BASE}/api/platform/nlp/${id}/adoption`, { data: { action: 'apply', finalNlp: '完全不同的文本' } })
  const again = await jsonOf(res)
  check('repeat apply: not overwritten', res.status() === 200 && again?.adoptedStepCount === 1 && again?.status === 'applied', JSON.stringify(again))
  res = await admin.post(`${BASE}/api/platform/nlp/${id}/adoption`, { data: { action: 'discard' } })
  const discard = await jsonOf(res)
  check('discard after apply: stays applied', res.status() === 200 && discard?.status === 'applied', JSON.stringify(discard))

  // 4) discard 路径
  res = await admin.post(`${BASE}/api/platform/nlp/optimize`, { data: { nlp: '点击查询按钮', projectId, mode: 'rewrite', source: 'create' }, timeout: 180000 })
  const opt2 = await jsonOf(res)
  if (opt2?.optimizeId) optimizeIds.push(opt2.optimizeId)
  res = await admin.post(`${BASE}/api/platform/nlp/${opt2?.optimizeId}/adoption`, { data: { action: 'discard' } })
  check('discard: discarded', res.status() === 200 && (await jsonOf(res))?.status === 'discarded', `optimizeId=${opt2?.optimizeId}`)

  // 5) 归属校验：别的用户不能替我上报
  const username = `p8tmp_${Date.now().toString(36)}`
  res = await admin.post(`${BASE}/api/platform/users`, { data: { username, password: 'P8tmp@12345', role: 'general' } })
  const created = await jsonOf(res)
  const userId = created?.id ?? created?.data?.id
  check('create temp user', res.status() < 300 && !!userId, `status=${res.status()} id=${userId}`)
  const other = await request.newContext({ extraHTTPHeaders: { 'Content-Type': 'application/json' } })
  res = await other.post(`${BASE}/api/platform/auth/login`, { data: { username, password: 'P8tmp@12345' } })
  check('login temp user', res.status() === 200, String(res.status()))
  res = await other.post(`${BASE}/api/platform/nlp/${id}/adoption`, { data: { action: 'apply', finalNlp: 'x' } })
  const denied = await jsonOf(res)
  check('other user reporting my record: 400 无权', res.status() === 400 && /无权/.test(denied?.error || ''), `status=${res.status()} ${JSON.stringify(denied)}`)

  // 6) 未登录
  const anon = await request.newContext()
  res = await anon.post(`${BASE}/api/platform/nlp/${id}/adoption`, { data: { action: 'discard' } })
  check('anonymous: rejected', res.status() === 401 || res.status() === 403, String(res.status()))

  // 7) stats：逐日天数 = min(7, 窗口)
  res = await admin.get(`${BASE}/api/platform/nlp/stats?days=30`)
  const s30 = await jsonOf(res)
  check('stats days=30: daily 7, applied>=1', res.status() === 200 && s30?.windowDays === 30 && s30?.daily?.length === 7 && s30?.appliedCount >= 1, JSON.stringify({ ...s30, daily: undefined }))
  res = await admin.get(`${BASE}/api/platform/nlp/stats?days=3`)
  const s3 = await jsonOf(res)
  check('stats days=3: daily 3', res.status() === 200 && s3?.windowDays === 3 && s3?.daily?.length === 3, `windowDays=${s3?.windowDays} daily=${s3?.daily?.length}`)

  if (userId) {
    res = await admin.delete(`${BASE}/api/platform/users/${userId}`)
    check('cleanup: temp user deleted', res.status() < 300, String(res.status()))
  }
  console.log('OPTIMIZE_IDS=' + optimizeIds.join(','))
  console.log(`\n${results.filter(r => r.ok).length}/${results.length} PASS`)
})().catch(e => { console.error('CHECK ERROR', e.message); console.log('OPTIMIZE_IDS=' + optimizeIds.join(',')); process.exit(2) })
