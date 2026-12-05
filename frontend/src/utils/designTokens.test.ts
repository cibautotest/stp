import { describe, it, expect } from 'vitest'
import { alphaColor, cssColor, chartColors } from './designTokens'

describe('alphaColor', () => {
  it('6 位十六进制转 rgba', () => {
    expect(alphaColor('#2e9e6e', 0.3)).toBe('rgba(46, 158, 110, 0.3)')
    expect(alphaColor('#d64545', 0.05)).toBe('rgba(214, 69, 69, 0.05)')
  })

  it('3 位十六进制按位展开', () => {
    expect(alphaColor('#fff', 0.5)).toBe('rgba(255, 255, 255, 0.5)')
    expect(alphaColor('#4d6bfe', 1)).toBe('rgba(77, 107, 254, 1)')
  })

  it('无法解析的颜色回退为黑色半透明而不是抛错', () => {
    expect(alphaColor('var(--color-success)', 0.2)).toBe('rgba(0, 0, 0, 0.2)')
    expect(alphaColor('', 0.2)).toBe('rgba(0, 0, 0, 0.2)')
  })
})

describe('cssColor', () => {
  it('令牌不存在时返回回退值', () => {
    expect(cssColor('--__not_a_token__', '#123456')).toBe('#123456')
  })

  it('图表语义色始终返回可用的颜色值（取不到令牌时用品牌色回退）', () => {
    expect(chartColors.success()).toMatch(/^#[0-9a-f]{6}$/i)
    expect(chartColors.danger()).toMatch(/^#[0-9a-f]{6}$/i)
    expect(chartColors.warning()).toMatch(/^#[0-9a-f]{6}$/i)
    expect(chartColors.primary()).toMatch(/^#[0-9a-f]{6}$/i)
  })
})
