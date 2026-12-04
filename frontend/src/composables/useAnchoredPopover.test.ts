import { describe, it, expect } from 'vitest'
import { placeNearAnchor } from './useAnchoredPopover'

const viewport = { width: 1280, height: 720 }
const size = { width: 300, height: 120 }

describe('placeNearAnchor：点击弹层相对锚点定位并保持在视口内', () => {
  it('常规：显示在锚点下方，左边缘相对锚点左移 12px', () => {
    const pos = placeNearAnchor({ left: 200, right: 280, top: 100, bottom: 124 }, size, viewport)
    expect(pos).toEqual({ left: 188, top: 130 })
  })

  it('右侧贴边：整体左移，右边缘不超出视口', () => {
    const pos = placeNearAnchor({ left: 1200, right: 1260, top: 100, bottom: 124 }, size, viewport)
    expect(pos.left).toBe(1280 - 300 - 8)
    expect(pos.left + size.width).toBeLessThanOrEqual(viewport.width - 8)
  })

  it('左侧不小于 8px 边距', () => {
    const pos = placeNearAnchor({ left: 2, right: 20, top: 100, bottom: 124 }, size, viewport)
    expect(pos.left).toBe(8)
  })

  it('下方空间不足且上方放得下：翻到锚点上方', () => {
    const pos = placeNearAnchor({ left: 200, right: 280, top: 650, bottom: 674 }, size, viewport)
    expect(pos.top).toBe(650 - 120 - 6)
  })

  it('下方空间不足但上方也放不下（锚点本身很高）：留在下方并夹在视口内', () => {
    const pos = placeNearAnchor({ left: 200, right: 280, top: 100, bottom: 660 }, size, viewport)
    expect(pos.top).toBe(viewport.height - 120 - 8)
  })

  it('end 对齐：弹层右边缘与锚点右边缘对齐（用于输入框右侧状态点）', () => {
    const pos = placeNearAnchor({ left: 900, right: 912, top: 40, bottom: 52 }, size, viewport, 'end')
    expect(pos).toEqual({ left: 912 - 300, top: 52 + 6 })
  })

  it('不修改传入的锚点对象', () => {
    const anchor = { left: 200, right: 280, top: 100, bottom: 124 }
    placeNearAnchor(anchor, size, viewport)
    expect(anchor).toEqual({ left: 200, right: 280, top: 100, bottom: 124 })
  })
})
