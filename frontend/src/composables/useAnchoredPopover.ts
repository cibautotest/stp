import { nextTick, onBeforeUnmount, onMounted, ref, type Ref } from 'vue'

/**
 * 点击弹层（占位符解析链卡片）的共享逻辑，供 PlaceholderEditor / CodeViewer / PlaceholderInput 使用。
 * - 弹层由宿主 Teleport 到 body 并 `position: fixed`，不受容器 overflow 裁切、也不受祖先 transform 影响而错位；
 * - 关闭时机：按下弹层以外的任意位置、页面任意区域滚动、窗口缩放、按 Esc；宿主还可在文档变化 / 容器尺寸变化时调 close()。
 */

export interface AnchorRect { left: number; right: number; top: number; bottom: number }
export interface PlacedPosition { left: number; top: number }
export type PopoverAlign = 'start' | 'end'

const MARGIN = 8
const GAP = 6
/** start 对齐时弹层左边缘相对锚点左边缘再左移的像素（视觉上更贴近触发文字） */
const START_OFFSET = 12

/**
 * 计算弹层位置（纯函数）：优先显示在锚点下方；下方放不下且上方放得下时翻到上方；
 * 左右夹在视口内。`align = 'end'` 时弹层右边缘对齐锚点右边缘，否则左边缘对齐（再左移 12px）。
 */
export function placeNearAnchor(
  anchor: AnchorRect,
  size: { width: number; height: number },
  viewport: { width: number; height: number },
  align: PopoverAlign = 'start',
): PlacedPosition {
  const clampLeft = (raw: number) => {
    const maxLeft = Math.max(MARGIN, viewport.width - size.width - MARGIN)
    return Math.max(MARGIN, Math.min(raw, maxLeft))
  }
  const below = anchor.bottom + GAP
  const above = anchor.top - size.height - GAP
  let top = below
  if (below + size.height > viewport.height - MARGIN && above >= MARGIN) top = above
  top = Math.max(MARGIN, Math.min(top, Math.max(MARGIN, viewport.height - size.height - MARGIN)))
  return { left: clampLeft(align === 'end' ? anchor.right - size.width : anchor.left - START_OFFSET), top }
}

export function useAnchoredPopover<T>() {
  /** 弹层根元素（模板中 ref） */
  const el = ref<HTMLElement>()
  const state = ref<PlacedPosition & { visible: boolean }>({ visible: false, left: 0, top: 0 })
  /** 打开时传入的数据（如占位符名），弹层内容据此渲染 */
  const data = ref<T | null>(null) as Ref<T | null>

  const close = () => { state.value.visible = false }

  const open = async (payload: T, anchor: AnchorRect, align: PopoverAlign = 'start') => {
    data.value = payload
    // 先用一个粗略位置渲染出来，量到真实尺寸后再精确定位
    state.value = { visible: true, ...placeNearAnchor(anchor, { width: 380, height: 200 }, { width: window.innerWidth, height: window.innerHeight }, align) }
    await nextTick()
    const node = el.value
    if (!node || !state.value.visible) return
    const placed = placeNearAnchor(
      anchor,
      { width: node.offsetWidth, height: node.offsetHeight },
      { width: window.innerWidth, height: window.innerHeight },
      align,
    )
    // 仍处于同一次打开才应用（期间被关闭 / 重新打开则忽略）
    if (state.value.visible) state.value = { visible: true, ...placed }
  }

  const onPointerDown = (e: Event) => {
    if (!state.value.visible) return
    if (el.value?.contains(e.target as Node)) return
    close()
  }
  const onScroll = (e: Event) => {
    if (!state.value.visible) return
    // 弹层自身内容滚动不算
    if (el.value?.contains(e.target as Node)) return
    close()
  }
  const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') close() }

  onMounted(() => {
    // 捕获阶段：先于 CodeMirror 的 click 处理，保证"点别的占位符"是"关旧的 → 开新的"
    document.addEventListener('pointerdown', onPointerDown, true)
    // scroll 不冒泡，捕获阶段才能收到任意区域的滚动
    window.addEventListener('scroll', onScroll, true)
    window.addEventListener('resize', close)
    document.addEventListener('keydown', onKey)
  })
  onBeforeUnmount(() => {
    document.removeEventListener('pointerdown', onPointerDown, true)
    window.removeEventListener('scroll', onScroll, true)
    window.removeEventListener('resize', close)
    document.removeEventListener('keydown', onKey)
  })

  return { el, state, data, open, close }
}
