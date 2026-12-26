/**
 * 用例详情页「测试描述 / 脚本」双栏布局的纯计算：
 * 展开代码面板时默认 50/50，可拖拽分隔线调宽；比例同时受百分比与像素下限约束。
 */
export const SPLIT_HANDLE_WIDTH = 10
export const SPLIT_DEFAULT_RATIO = 0.5
export const SPLIT_MIN_RATIO = 0.3
export const SPLIT_MAX_RATIO = 0.7
export const SPLIT_MIN_LEFT_PX = 320
export const SPLIT_MIN_RIGHT_PX = 360

/** 把左栏占比限制在 [30%, 70%]，且左右栏各自不小于最小像素宽度；约束冲突或输入非法时回退 50/50 */
export function clampSplitRatio(ratio: number, usableWidth: number): number {
  if (!Number.isFinite(ratio) || !Number.isFinite(usableWidth) || usableWidth <= 0) {
    return SPLIT_DEFAULT_RATIO
  }
  const min = Math.max(SPLIT_MIN_RATIO, SPLIT_MIN_LEFT_PX / usableWidth)
  const max = Math.min(SPLIT_MAX_RATIO, 1 - SPLIT_MIN_RIGHT_PX / usableWidth)
  if (min > max) return SPLIT_DEFAULT_RATIO
  return Math.min(max, Math.max(min, ratio))
}

/** 拖拽分隔线：按水平位移换算左栏占比并约束到合法范围 */
export function nextSplitRatio(startRatio: number, deltaX: number, usableWidth: number): number {
  if (!Number.isFinite(usableWidth) || usableWidth <= 0) return SPLIT_DEFAULT_RATIO
  return clampSplitRatio(startRatio + deltaX / usableWidth, usableWidth)
}
