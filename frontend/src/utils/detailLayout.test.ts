import { describe, it, expect } from 'vitest'
import {
  SPLIT_DEFAULT_RATIO,
  SPLIT_MAX_RATIO,
  SPLIT_MIN_RATIO,
  clampSplitRatio,
  nextSplitRatio,
} from './detailLayout'

describe('clampSplitRatio', () => {
  it('宽屏下限制在 30% - 70%', () => {
    expect(clampSplitRatio(0.2, 1600)).toBe(SPLIT_MIN_RATIO)
    expect(clampSplitRatio(0.8, 1600)).toBe(SPLIT_MAX_RATIO)
    expect(clampSplitRatio(0.42, 1600)).toBe(0.42)
  })

  it('窄屏下左栏不小于 320px', () => {
    // 750px 可用宽度：320 / 750 ≈ 0.4267，比 30% 更严格
    expect(clampSplitRatio(0.3, 750)).toBeCloseTo(320 / 750, 6)
  })

  it('窄屏下右栏不小于 360px', () => {
    // 750px 可用宽度：右栏最小 360 → 左栏最大 390 → 390 / 750 = 0.52
    expect(clampSplitRatio(0.7, 750)).toBeCloseTo(1 - 360 / 750, 6)
  })

  it('宽高约束互相冲突时回退到 50/50', () => {
    // 可用 600px：左栏最小 320 → 53.3%，右栏最小 360 → 左栏最大 40%
    expect(clampSplitRatio(0.6, 600)).toBe(SPLIT_DEFAULT_RATIO)
  })

  it('非法输入安全回退到 50/50', () => {
    expect(clampSplitRatio(Number.NaN, 1200)).toBe(SPLIT_DEFAULT_RATIO)
    expect(clampSplitRatio(0.4, 0)).toBe(SPLIT_DEFAULT_RATIO)
    expect(clampSplitRatio(0.4, -10)).toBe(SPLIT_DEFAULT_RATIO)
  })
})

describe('nextSplitRatio', () => {
  it('按拖动像素换算比例并受约束', () => {
    expect(nextSplitRatio(0.5, 100, 1000)).toBeCloseTo(0.6, 6)
    expect(nextSplitRatio(0.5, -100, 1000)).toBeCloseTo(0.4, 6)
    // 拖到最右侧仍不超过 70%（1600px 下像素约束 320/360 不生效）
    expect(nextSplitRatio(0.5, 500, 1600)).toBe(SPLIT_MAX_RATIO)
    // 拖到最左侧仍不小于 30%
    expect(nextSplitRatio(0.5, -500, 1600)).toBe(SPLIT_MIN_RATIO)
  })

  it('可用宽度非法时回退到 50/50', () => {
    expect(nextSplitRatio(0.4, 50, 0)).toBe(SPLIT_DEFAULT_RATIO)
  })
})
