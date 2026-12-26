import { describe, expect, it } from 'vitest'
import {
  LEGACY_CACHE_TAB_KEY,
  buildCacheCodeView,
  buildCacheTabs,
  formatCacheSize,
  parseCacheContent,
  tokenizeYamlLine,
} from './cacheView'

const SAMPLE = `midsceneVersion: 1.12.2
cacheId: c1__env_e1
caches:
  - type: plan
    prompt: 点击登录
    yamlWorkflow: |
      tasks:
        - name: 点击登录
          flow:
            - aiTap: ''
              locate: 登录按钮
  - type: locate
    prompt: 登录按钮
    cache:
      xpaths:
        - /html/body/div/button
        - /html/body/div/button[2]
`

describe('parseCacheContent', () => {
  it('按 caches[] 拆成节点并提取 yamlWorkflow / cache', () => {
    const parsed = parseCacheContent(SAMPLE)
    expect(parsed.nodes).toHaveLength(2)
    expect(parsed.nodes[0]).toMatchObject({
      index: 0,
      type: 'plan',
      prompt: '点击登录',
      meta: 'yamlWorkflow',
    })
    expect(parsed.nodes[0].body).toContain('aiTap')
    expect(parsed.nodes[1]).toMatchObject({
      index: 1,
      type: 'locate',
      prompt: '登录按钮',
      meta: '2 个 xpath',
    })
    expect(parsed.nodes[1].body).toContain('/html/body/div/button')
  })

  it('非缓存结构或非法 YAML 退回原始文本', () => {
    expect(parseCacheContent('').nodes).toEqual([])
    expect(parseCacheContent('foo: bar').nodes).toEqual([])
    const bad = parseCacheContent('caches:\n  - type: [broken')
    expect(bad.nodes).toEqual([])
    expect(bad.raw).toContain('broken')
    expect(bad.parseError).toBeTruthy()
  })
})

describe('buildCacheTabs', () => {
  it('基础缓存 + 基础分片 + 环境分片，环境按名称排序', () => {
    const tabs = buildCacheTabs(
      'legacy-content',
      [
        { cacheKey: 'env_e2', content: 'UAT' },
        { cacheKey: 'base', content: 'BASE' },
        { cacheKey: 'env_e1', content: 'SIT' },
      ],
      { env_e1: 'SIT', env_e2: 'UAT' },
    )
    expect(tabs.map(t => t.label)).toEqual(['基础缓存', '基础缓存（分片）', 'SIT', 'UAT'])
    expect(tabs.map(t => t.key)).toEqual([LEGACY_CACHE_TAB_KEY, 'base', 'env_e1', 'env_e2'])
    expect(tabs[0].kind).toBe('legacy')
    expect(tabs[2]).toMatchObject({ kind: 'shard', cacheKey: 'env_e1', sublabel: 'env_e1' })
  })

  it('无 legacy 时 base 分片显示为基础缓存；查不到环境名回退 cacheKey', () => {
    const tabs = buildCacheTabs('', [
      { cacheKey: 'base', content: 'BASE' },
      { cacheKey: 'env_deleted', content: 'X' },
    ])
    expect(tabs.map(t => t.label)).toEqual(['基础缓存', 'env_deleted'])
  })

  it('空内容不生成页签', () => {
    expect(buildCacheTabs('', [])).toEqual([])
    expect(buildCacheTabs('   ', [])).toEqual([])
  })
})

describe('formatCacheSize', () => {
  it('按 KB / MB 格式化', () => {
    expect(formatCacheSize(0)).toBe('0 KB')
    expect(formatCacheSize(2048)).toBe('2.0 KB')
    expect(formatCacheSize(1024 * 1024 * 2)).toBe('2.0 MB')
  })
})

describe('tokenizeYamlLine', () => {
  it('着色 key/value/数字/布尔/块标量/注释', () => {
    expect(tokenizeYamlLine('  - type: plan').map(t => `${t.cls}:${t.text}`)).toEqual([
      'ws:  ', 'punct:-', 'ws: ', 'key:type', 'punct::', 'ws: ', 'str:plan',
    ])
    expect(tokenizeYamlLine('midsceneVersion: 1.12.2').find(t => t.cls === 'num')?.text).toBe('1.12.2')
    expect(tokenizeYamlLine('cacheable: false').find(t => t.cls === 'bool')?.text).toBe('false')
    expect(tokenizeYamlLine('yamlWorkflow: |-').find(t => t.cls === 'op')?.text).toBe('|-')
    expect(tokenizeYamlLine('key: value # note').find(t => t.cls === 'comment')?.text).toBe('# note')
  })
})

describe('buildCacheCodeView', () => {
  it('按缩进生成可折叠区域，缓存节点提取 prompt 摘要', () => {
    const view = buildCacheCodeView(SAMPLE)
    expect(view.lines.length).toBeGreaterThan(8)
    const nodeFold = view.folds.find(f => f.isNodeHeader && f.summary === '点击登录')
    expect(nodeFold).toBeTruthy()
    expect(nodeFold!.end).toBeGreaterThan(nodeFold!.start + 3)
    const header = view.lines[nodeFold!.start]
    expect(header.foldId).toBe(nodeFold!.id)
    expect(header.foldCount).toBe(nodeFold!.end - nodeFold!.start)
    // 节点内部字段也可折叠（如 yamlWorkflow / cache）
    expect(view.folds.some(f => !f.isNodeHeader && f.end > f.start)).toBe(true)
  })

  it('空内容返回空行列表', () => {
    expect(buildCacheCodeView('')).toEqual({ lines: [], folds: [] })
  })

  it('plan 内的 locate 引用匹配顶层 locate 节点并带出 cache 数据', () => {
    const view = buildCacheCodeView(SAMPLE)
    const refLine = view.lines.find(l => l.locateRef?.prompt === '登录按钮')
    expect(refLine).toBeTruthy()
    expect(refLine!.locateRef).toMatchObject({
      prompt: '登录按钮',
      matched: true,
      nodeIndex: 2,
      xpaths: ['/html/body/div/button', '/html/body/div/button[2]'],
    })
    expect(refLine!.locateRef!.nodeYaml).toContain('type: locate')
    expect(refLine!.locateRef!.nodeYaml).toContain('prompt: 登录按钮')
    expect(refLine!.locateRef!.nodeYaml).toContain('cache:')
    expect(refLine!.locateRef!.nodeYaml).toContain('xpaths:')
    expect(refLine!.locateRef!.nodeYaml).toContain('/html/body/div/button')
  })

  it('未找到对应 locate 节点时标记为未匹配', () => {
    const yaml = [
      'caches:',
      '  - type: plan',
      '    prompt: 点击不存在的按钮',
      '    yamlWorkflow: |',
      '      tasks:',
      '        - name: 点击',
      '          flow:',
      '            - aiTap: \'\'',
      '              locate: 不存在的按钮',
      '  - type: locate',
      '    prompt: 其它按钮',
      '    cache:',
      '      xpaths:',
      '        - /html/body/div',
    ].join('\n')
    const view = buildCacheCodeView(yaml)
    const refLine = view.lines.find(l => l.raw.includes('locate: 不存在的按钮'))
    expect(refLine?.locateRef).toEqual({ prompt: '不存在的按钮', matched: false })
  })
})
