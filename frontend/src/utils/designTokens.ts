/**
 * 设计令牌的运行时取值。
 *
 * 给 ECharts 这类 canvas 渲染的场景用——它们不认 CSS 的 var()，只能拿到真实色值。
 * 颜色的唯一来源仍然是 variables.scss，这里只是把 :root 上的值读出来；读不到时用回退值。
 */
export function cssColor(token: string, fallback: string): string {
  if (typeof window === 'undefined' || typeof getComputedStyle !== 'function') return fallback
  try {
    return getComputedStyle(document.documentElement).getPropertyValue(token).trim() || fallback
  } catch {
    return fallback
  }
}

/** `#rgb` / `#rrggbb` → `rgba(r, g, b, alpha)`，用于面积图渐变；解析不了时回退为黑色半透明而不是抛错 */
export function alphaColor(hex: string, alpha: number): string {
  let h = String(hex ?? '').trim().replace(/^#/, '')
  if (h.length === 3) h = h.split('').map(c => c + c).join('')
  const n = parseInt(h.slice(0, 6), 16)
  if (Number.isNaN(n)) return `rgba(0, 0, 0, ${alpha})`
  return `rgba(${(n >> 16) & 255}, ${(n >> 8) & 255}, ${n & 255}, ${alpha})`
}

/** 图表语义色：与页面标签、徽标用的是同一组品牌状态色 */
export const chartColors = {
  success: () => cssColor('--color-success', '#2e9e6e'),
  danger: () => cssColor('--color-danger', '#d64545'),
  warning: () => cssColor('--color-warning', '#d9852b'),
  primary: () => cssColor('--color-primary', '#4d6bfe'),
}
